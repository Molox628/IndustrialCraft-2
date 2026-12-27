package ic2.port.energy;

import ic2.api.energy.Side;
import ic2.port.config.ExperimentalConfig;
import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** Shared slot contract for the menu, automation and server ticks. */
public final class StorageSlots {
    private static final List<EquipmentSlot> ARMOR = List.of(EquipmentSlot.FEET, EquipmentSlot.LEGS,
            EquipmentSlot.CHEST, EquipmentSlot.HEAD);

    public static boolean accepts(int slot, ItemStack stack, int tier) {
        return (slot == 0 || slot == 1) && EnergizedItem.accepts(stack, tier, slot == 1);
    }

    public static boolean canInsert(int slot, ItemStack stack, int tier, Direction face) {
        int preferred = face == null ? -1 : StorageLayout.preferredSocket(Side.valueOf(face.name()));
        return accepts(slot, stack, tier)
                && StorageLayout.socketReachable(slot, preferred, accepts(1 - slot, stack, tier));
    }

    public static boolean canExtract(Container tile, int slot, Direction face) {
        if (slot != 0 && slot != 1) return false;
        int preferred = face == null ? -1 : StorageLayout.preferredSocket(Side.valueOf(face.name()));
        return StorageLayout.socketReachable(slot, preferred, !tile.getItem(1 - slot).isEmpty());
    }

    public static int discharge(ItemStack stack, int tier, int room) {
        return EnergizedItem.transfer(stack,tier,room,true);
    }

    /** The two slots may exchange equal amounts. Their owner still has to save both stacks. */
    public static double exchange(Container tile, int tier, double stored, int capacity) {
        double afterCharge = EnergizedItem.exchange(tile.getItem(0), tier, stored, capacity, false);
        double afterDischarge = EnergizedItem.exchange(tile.getItem(1), tier, afterCharge, capacity, true);
        if (afterCharge != stored || afterDischarge != afterCharge) tile.setChanged();
        return afterDischarge;
    }

    /** The pad bypasses per-item transfer limits. Each stack gets at most two ticks of output. */
    public static double chargePlayer(Player player, int tier, double stored) {
        double remaining = stored;
        for (var slot : ARMOR) remaining -= chargeWorn(player.getItemBySlot(slot), tier, remaining);
        for (var stack : player.getInventory().getNonEquipmentItems()) {
            if (remaining == 0) break;
            remaining -= chargeWorn(stack, tier, remaining);
        }
        if (remaining < stored) player.getInventory().setChanged();
        return remaining;
    }

    private static double chargeWorn(ItemStack stack, int tier, double remaining) {
        if (remaining <= 0 || stack.isEmpty() || !EnergizedItem.accepts(stack, tier, false)) return 0;
        double amount = StoredEnergy.movable(remaining, EnergizedItem.exactCharge(stack),
                EnergizedItem.device(stack).capacity(), StorageLayout.padOffer(tier, Integer.MAX_VALUE));
        return EnergizedItem.addCraftingCharge(stack, amount);
    }

    public static void saveFraction(ValueOutput out, double fraction) {
        if (fraction > 0) out.putDouble("ic2EnergyFraction", fraction);
    }

    public static double readFraction(ValueInput in, int whole, int capacity) {
        return StoredEnergy.fraction(whole, in.getDoubleOr("ic2EnergyFraction", 0), capacity);
    }

    public static void retain(List<ItemStack> drops, Block block, int eu, double fraction) {
        double ratio = Math.clamp(ExperimentalConfig.number("balance/energyRetainedInStorageBlockDrops", .8), 0, 1);
        double retained = StoredEnergy.total(eu, fraction) * ratio;
        if (retained > 0) for (var stack : drops) {
            if (stack.getItem() == block.asItem() && stack.getCount() == 1) {
                CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
                    tag.putInt("ic2StoredEu", (int)retained);
                    double remainder = retained - (int)retained;
                    if (remainder > 0) tag.putDouble("ic2StoredEuFraction", remainder);
                    else tag.remove("ic2StoredEuFraction");
                });
                break;
            }
        }
    }

    public static int retained(ItemStack stack, int capacity) {
        // The original BlockItem tooltip truncates to a whole EU.
        return (int)retainedExact(stack, capacity);
    }

    public static double retainedExact(ItemStack stack, int capacity) {
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        double raw = tag.getDoubleOr("ic2StoredEu", -1);
        if (!Double.isFinite(raw) || raw < 0 || raw > capacity || raw != (int)raw) return 0;
        int stored = (int)raw;
        return StoredEnergy.total(stored, StoredEnergy.fraction(stored, tag.getDoubleOr("ic2StoredEuFraction", 0), capacity));
    }

    private StorageSlots() {}
}
