package ic2.port.energy;

import ic2.api.energy.ElectricDevice;
import ic2.port.equipment.JetpackAttachment;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;

/** Stack-local charge, shared by storage blocks, power tools and rechargeable batteries. */
public final class EnergizedItem extends Item implements ElectricDevice {
    private static final String CHARGE = "ic2Charge";
    private static final String FRACTION = "ic2ChargeFraction";
    private final Battery battery;
    EnergizedItem(Properties properties, Battery battery) {
        super(properties.stacksTo(1));
        this.battery = battery;
    }
    @Override public int tier() { return battery.tier(); }
    @Override public int capacity() { return battery.capacity(); }
    @Override public int transferLimit() { return battery.transferLimit(); }
    @Override public boolean canProvideEnergy() { return true; }
    int stage(ItemStack stack) { return battery.stage(charge(stack)); }

    static final class Disposable extends Item implements ElectricDevice {
        Disposable(Properties properties) { super(properties); }
        @Override public int tier() { return 1; }
        @Override public int capacity() { return 1200; }
        @Override public int transferLimit() { return capacity(); }
        @Override public boolean canProvideEnergy() { return true; }
        @Override public InteractionResult use(Level level, Player player, InteractionHand hand) {
            ItemStack source = player.getItemInHand(hand);
            // Simulate the whole hotbar before consuming an indivisible cell.
            int[] amounts = new int[9];
            int left = capacity();
            for (int i = 0; i < amounts.length && left > 0; i++) {
                var target = player.getInventory().getItem(i);
                if (!accepts(target, tier(), false)) continue;
                amounts[i] = Math.min(left, room(target));
                left -= amounts[i];
            }
            if (left > 0) return InteractionResult.PASS;
            if (!level.isClientSide()) {
                for (int i = 0; i < amounts.length; i++) {
                    if (amounts[i] > 0) addCraftingCharge(player.getInventory().getItem(i), amounts[i]);
                }
                source.shrink(1);
                player.getInventory().setChanged();
            }
            return InteractionResult.SUCCESS;
        }
    }

    public static boolean isBattery(ItemStack stack, int tier) {
        if (stack.getItem() instanceof Disposable) return tier >= 1 && !stack.isEmpty();
        return stack.getCount() == 1 && stack.getItem() instanceof ElectricDevice d && d.tier() <= tier;
    }
    /** A chest item with an attached pack uses its own cell if it already has one. */
    public static ElectricDevice device(ItemStack stack) {
        if (stack.getItem() instanceof ElectricDevice cell) return cell;
        return JetpackAttachment.cell(stack);
    }

    private static final Identifier ENERGIUM = Identifier.fromNamespaceAndPath("ic2","energium_dust");

    private static int oneUse(ItemStack stack, int tier) {
        if (stack.isEmpty()) return 0;
        if (stack.getItem() instanceof Disposable cell) return tier >= cell.tier() ? cell.capacity() : 0;
        if (stack.is(Items.REDSTONE)) return 800;
        return ENERGIUM.equals(BuiltInRegistries.ITEM.getKey(stack.getItem())) ? 16_000 : 0;
    }

    private static boolean compatible(ItemStack stack, int tier, boolean discharge) {
        if (stack.getCount() != 1 || stack.getItem() instanceof Disposable) return false;
        ElectricDevice cell = device(stack);
        return cell != null && cell.tier() <= tier && (!discharge || cell.canProvideEnergy());
    }

    /** Match the original slots' simulated charge/discharge, including the starting state of the item. */
    public static boolean accepts(ItemStack stack, int tier, boolean discharge) {
        if (discharge && oneUse(stack,tier) > 0) return true;
        if (!compatible(stack,tier,discharge)) return false;
        return discharge ? exactCharge(stack) > 0 : exactCharge(stack) < device(stack).capacity();
    }

    /** Whole-EU machines must release a cell with an unusable sub-EU tail. */
    public static boolean drainedWhole(ItemStack stack, int tier) {
        return compatible(stack, tier, true) && charge(stack) == 0;
    }

    public static boolean complete(ItemStack stack, int tier, boolean discharge) {
        return compatible(stack,tier,discharge) && exactCharge(stack) ==
                (discharge ? 0 : device(stack).capacity());
    }

    public static int charge(ItemStack stack) {
        return (int)exactCharge(stack);
    }

    public static double exactCharge(ItemStack stack) {
        if (stack.getItem() instanceof Disposable battery && !stack.isEmpty()) return battery.capacity();
        ElectricDevice d = device(stack);
        if (stack.getCount() != 1 || d == null) return 0;
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        double raw = tag.getDoubleOr(CHARGE, 0);
        if (raw < 0 || raw > d.capacity() || raw != (int)raw) return 0;
        int whole = (int)raw;
        return StoredEnergy.total(whole, StoredEnergy.fraction(whole, tag.getDoubleOr(FRACTION, 0), d.capacity()));
    }

    public static int room(ItemStack stack) {
        ElectricDevice cell = device(stack);
        return cell == null || stack.getCount() != 1 ? 0 : (int)(cell.capacity() - exactCharge(stack));
    }

    private static void store(ItemStack stack, double value) {
        int amount = (int)value;
        double fraction = value - amount;
        if (stack.getItem() instanceof EnergizedItem item) {
            var model = stack.getOrDefault(DataComponents.CUSTOM_MODEL_DATA, CustomModelData.EMPTY);
            int stage = item.battery.stage(amount);
            if (!Float.valueOf(stage).equals(model.getFloat(0)))
                stack.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(List.of((float)stage),
                        model.flags(), model.strings(), model.colors()));
        }
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            if (amount == 0) tag.remove(CHARGE);
            else tag.putInt(CHARGE, amount);
            if (fraction > 0) tag.putDouble(FRACTION, fraction);
            else tag.remove(FRACTION);
        });
        ic2.port.equipment.ToolAttack.chargeChanged(stack);
    }
    /** AdvRecipe carries input EU across crafting without the per-tick transfer limit. */
    public static int addCraftingCharge(ItemStack result, long extraEu) {
        return (int)addCraftingCharge(result, (double)Math.min(extraEu, room(result)));
    }

    public static double addCraftingCharge(ItemStack result, double extraEu) {
        ElectricDevice cell = device(result);
        if (extraEu <= 0 || cell == null || result.getItem() instanceof Disposable || result.getCount() != 1) return 0;
        double old = exactCharge(result);
        double accepted = StoredEnergy.movable(extraEu, old, cell.capacity(), extraEu);
        if (accepted > 0) store(result, old + accepted);
        return accepted;
    }

    /** Consume a tool action or leave the stack unchanged when the charge is insufficient. */
    public static boolean consume(ItemStack stack, int amount) {
        double current = exactCharge(stack);
        if (amount <= 0 || current < amount) return false;
        store(stack, current - amount);
        return true;
    }
    /** External electric-item discharge, without a per-tick limit or a disposable fuel fallback. */
    public static int manualDischarge(ItemStack stack, int tier, int limit) {
        if (limit <= 0 || !compatible(stack,tier,true)) return 0;
        int sent = Math.min(charge(stack),limit);
        return consume(stack,sent) ? sent : 0;
    }

    public static int transfer(ItemStack stack, int tier, int amount, boolean discharge) {
        if (amount <= 0 || stack.isEmpty()) return 0;
        int disposable = discharge ? oneUse(stack,tier) : 0;
        if (disposable > 0) return spend(stack, disposable, amount);
        if (!compatible(stack,tier,discharge)) return 0;
        double stored = exactCharge(stack);
        int moved = Battery.transfer(device(stack), tier, (int)stored, amount, discharge);
        if (!discharge) moved = Math.min(moved, (int)(device(stack).capacity() - stored));
        if (moved > 0) store(stack, stored + (discharge ? -moved : moved));
        return moved;
    }

    private static int spend(ItemStack stack, int nominal, double room) {
        int moved = StoredEnergy.disposable(nominal, room);
        if (moved > 0) stack.shrink(1);
        return moved;
    }

    /** Return the block's new balance. Only the stack is mutated here. */
    public static double exchange(ItemStack stack, int tier, double stored, int capacity, boolean discharge) {
        if (stack.isEmpty() || !(stored >= 0 && stored <= capacity)) return stored;
        int disposable = discharge ? oneUse(stack, tier) : 0;
        if (disposable > 0) return stored + spend(stack, disposable, capacity - stored);
        if (!compatible(stack, tier, discharge)) return stored;
        ElectricDevice cell = device(stack);
        double old = exactCharge(stack);
        double moved = discharge ? StoredEnergy.movable(old, stored, capacity, cell.transferLimit())
                : StoredEnergy.movable(stored, old, cell.capacity(), cell.transferLimit());
        if (moved == 0) return stored;
        store(stack, discharge ? old - moved : old + moved);
        return discharge ? stored + moved : stored - moved;
    }

    private static int mode(ItemStack stack) {
        int mode = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getIntOr("ic2Mode", 0);
        return mode >= 0 && mode < 3 ? mode : 0;
    }

    @Override public void inventoryTick(ItemStack stack, ServerLevel level, Entity owner, EquipmentSlot slot) {
        if (!(owner instanceof ServerPlayer player) || !battery.automatic()) return;
        int mode = mode(stack);
        if (!battery.active(level.getGameTime(), mode)) return;
        double initial = exactCharge(stack);
        double remaining = initial;
        double budget = transferLimit();
        for (int i = 0; i < 9 && remaining > 0 && budget > 0; i++) {
            ItemStack target = player.getInventory().getItem(i);
            if (mode == 2 && target == player.getMainHandItem()) continue;
            if (target.getItem() instanceof EnergizedItem item && item.battery.automatic()) continue;
            if (!compatible(target, tier(), false)) continue;
            var cell = device(target);
            double old = exactCharge(target);
            double amount = StoredEnergy.movable(remaining, old, cell.capacity(), Math.min(budget, cell.transferLimit()));
            if (amount > 0) {
                store(target, old + amount);
                remaining -= amount;
                budget -= amount;
            }
        }
        if (remaining < initial) {
            store(stack, remaining);
            player.getInventory().setChanged();
        }
    }

    @Override public boolean isBarVisible(ItemStack stack) { return EnergizedItem.charge(stack) < capacity(); }
    @Override public int getBarWidth(ItemStack stack) { return ChargeBar.width(EnergizedItem.charge(stack),capacity()); }
    @Override public int getBarColor(ItemStack stack) { return ChargeBar.color(EnergizedItem.charge(stack),capacity()); }
    @Override public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display,
                                         Consumer<Component> tooltip, TooltipFlag flag) {
        if (battery.automatic()) tooltip.accept(Component.translatable("ic2.charger." + mode(stack)));
    }
    @Override public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack source = player.getItemInHand(hand);
        if (battery.automatic()) {
            if (!level.isClientSide()) {
                int next = (mode(source) + 1) % 3;
                CustomData.update(DataComponents.CUSTOM_DATA, source, tag -> tag.putInt("ic2Mode", next));
                player.sendOverlayMessage(Component.translatable("ic2.charger." + next));
            }
            return InteractionResult.SUCCESS;
        }
        if (!level.isClientSide()) {
            double remaining = exactCharge(source);
            for (int i = 0; i < 9 && remaining > 0; i++) {
                ItemStack target = player.getInventory().getItem(i);
                if (source == target || !accepts(target, tier(), false)) continue;
                ElectricDevice device = device(target);
                double old = exactCharge(target);
                if (device.canProvideEnergy() && old > 0) continue;
                double amount = StoredEnergy.movable(remaining, old, device.capacity(), 2 * transferLimit());
                if (amount > 0) {
                    store(target, old + amount);
                    remaining -= amount;
                }
            }
            if (remaining != exactCharge(source)) {
                store(source, remaining);
                player.getInventory().setChanged();
            }
        }
        return InteractionResult.SUCCESS;
    }
}
