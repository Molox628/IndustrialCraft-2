package ic2.port.materials;

import dev.architectury.event.EventResult;
import dev.architectury.event.events.common.InteractionEvent;
import ic2.api.energy.Side;
import ic2.port.audio.AudioContent;
import ic2.port.devices.DeviceEntity;
import ic2.port.energy.EnergizedItem;
import ic2.port.equipment.Controls;
import ic2.port.equipment.Wearables;
import ic2.port.equipment.WrenchGeometry;
import ic2.port.logic.MachineHarvest;
import ic2.port.config.ExperimentalConfig;
import ic2.port.transport.TransportContent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.Vec3;

/** The classic wrench uses the clicked face. The new wrench also needs the actual hit coordinates. */
public final class WrenchItem extends Item {
    // Right-click dismantling is scoped to the exact tile. Precision mining
    // is identified separately from the player's loot context.
    private record Removal(ServerPlayer player, BlockPos pos, BlockEntity entity, ItemStack wrench) {}
    private static final ScopedValue<Removal> REMOVING = ScopedValue.newInstance();

    public static ItemStack miningTool(ServerPlayer player, BlockPos pos, ItemStack mainHand) {
        if (!REMOVING.isBound()) return mainHand;
        var action = REMOVING.get();
        return action.player == player && action.pos.equals(pos) ? action.wrench : mainHand;
    }

    static boolean removingPort(Player player, Vec3 origin) {
        if (origin == null || !REMOVING.isBound()) return false;
        var action = REMOVING.get();
        return action.entity == null && action.player == player && action.pos.equals(BlockPos.containing(origin));
    }

    static boolean dismantling(BlockEntity entity) {
        return entity != null && REMOVING.isBound() && REMOVING.get().entity == entity;
    }

    WrenchItem(Properties properties) { super(properties.durability(120)); }

    @Override public float getDestroySpeed(ItemStack stack, BlockState state) {
        return isPrecision(stack) && targetable(state) ? 6 : super.getDestroySpeed(stack, state);
    }

    @Override public boolean mineBlock(ItemStack stack, Level level, BlockState state, BlockPos pos, LivingEntity miner) {
        if (!isPrecision(stack) || state.getDestroySpeed(level, pos) == 0) return false;
        if (!level.isClientSide()) stack.hurtAndBreak(1, miner, InteractionHand.MAIN_HAND);
        return true;
    }

    public static void registerTargeting() {
        InteractionEvent.USE_ITEM_ON_BLOCK.register((level, player, hand, stack, state, hit) -> {
            if (!isPrecision(stack) || !targetable(state)) return EventResult.pass();
            return apply(player, hand, hit.getBlockPos(), hit.getDirection(), hit.getLocation())
                    ? EventResult.interruptTrue() : EventResult.interruptFalse();
        });
    }

    // Sneaking bypasses the block's useItemOn hook. Use the identical hit test on the item path.
    @Override public InteractionResult useOn(UseOnContext context) {
        if (!isPrecision(context.getItemInHand()) || !targetable(context.getClickedBlockState()))
            return InteractionResult.PASS;
        return apply(context.getPlayer(), context.getHand(), context.getClickedPos(), context.getClickedFace(),
                context.getClickLocation()) ? InteractionResult.SUCCESS : InteractionResult.FAIL;
    }

    static EventResult click(Player player, InteractionHand hand, BlockPos pos, Direction side) {
        var stack = player.getItemInHand(hand);
        if (stack.isEmpty() || side == null || player.isSpectator() || isPrecision(stack)) return EventResult.pass();
        if (!(stack.getItem() instanceof WrenchItem) && !electric(stack)) return EventResult.pass();
        if (!player.level().isLoaded(pos) || !targetable(player.level().getBlockState(pos))) return EventResult.pass();
        return apply(player, hand, pos, side, null) ? EventResult.interruptTrue() : EventResult.interruptFalse();
    }

    private static boolean electric(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(MaterialContent.id("electric_wrench"));
    }

    public static boolean isPrecision(ItemStack stack) {
        return stack.getItem() instanceof WrenchItem
                && BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(MaterialContent.id("wrench_new"));
    }

    public static Direction selected(BlockPos pos, Direction face, Vec3 hit) {
        Side selected = WrenchGeometry.hit(Side.valueOf(face.name()), hit.x - pos.getX(), hit.y - pos.getY(), hit.z - pos.getZ());
        return selected == null ? null : Direction.valueOf(selected.name());
    }

    private static EnumProperty<Direction> facing(BlockState state) {
        if (state.hasProperty(BlockStateProperties.FACING)) return BlockStateProperties.FACING;
        if (state.hasProperty(BlockStateProperties.FACING_HOPPER)) return BlockStateProperties.FACING_HOPPER;
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) return BlockStateProperties.HORIZONTAL_FACING;
        return null;
    }

    private static MachineHarvest.Facing rule(BlockState state) {
        return MachineHarvest.facing(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath());
    }

    public static boolean targetable(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("ic2")
                && (rule(state) != null || TransportContent.isPipe(state) || state.getBlock() instanceof LuminatorBlock);
    }

    public static boolean accepts(BlockState state, Direction direction) {
        if (TransportContent.isPipe(state) || state.getBlock() instanceof LuminatorBlock) return true;
        var property = facing(state);
        var allowed = rule(state);
        return allowed != null && allowed.accepts(Side.valueOf(direction.name()))
                && property != null && property.getPossibleValues().contains(direction)
                && state.getValue(property) != direction;
    }

    private static boolean apply(Player player, InteractionHand hand, BlockPos pos, Direction face, Vec3 hit) {
        if (player == null || player.isSpectator() || !player.isAlive() || !player.isWithinBlockInteractionRange(pos, 1)) return false;
        var stack = player.getItemInHand(hand);
        boolean precision = isPrecision(stack);
        boolean electric = electric(stack);
        if (stack.isEmpty() || precision != (hit != null) || !(stack.getItem() instanceof WrenchItem) && !electric) return false;
        var level = player.level();
        if (!level.isLoaded(pos) || !level.mayInteract(player, pos) || !player.mayUseItemAt(pos, face, stack)) return false;
        var state = level.getBlockState(pos);
        if (!targetable(state) || level.getBlockEntity(pos) instanceof DeviceEntity tile && !tile.permits(player)) return false;
        var property = facing(state);
        Direction target;
        if (precision) target = selected(pos, face, hit);
        else if (property == null) target = face;
        else {
            var current = Side.valueOf(state.getValue(property).name());
            var legacy = WrenchGeometry.legacy(current, Side.valueOf(face.name()), Controls.alt(player), player.isShiftKeyDown());
            target = Direction.valueOf(legacy.name());
        }
        if (target == null) return false;
        if (!accepts(state, target)) {
            // As in ItemToolWrench, removal is the fallback when rotation is impossible.
            // ItemToolWrenchNew only selects a facing and never dismantles the block.
            if (precision || electric && EnergizedItem.charge(stack) < 1000) return false;
            var entity = level.getBlockEntity(pos);
            if (state.hasBlockEntity() && entity == null || REMOVING.isBound()) return false;
            if (rule(state) == null || entity instanceof DeviceEntity device && !device.wrenchCanRemove(player)) return false;
            if (level.isClientSide()) return true;
            if (!(player instanceof ServerPlayer server)) return false;
            boolean packedInCreative = TransportContent.isStorageBox(state)
                    && entity instanceof net.minecraft.world.Container box && !box.isEmpty();
            if (!ScopedValue.where(REMOVING, new Removal(server, pos.immutable(), entity, stack)).call(() -> {
                if (!server.gameMode.destroyBlock(pos)) return false;
                if (entity == null ? level.getBlockState(pos).is(state.getBlock()) : level.getBlockEntity(pos) == entity)
                    return false;
                // Filled boxes already drop in playerWillDestroy. Never issue a second copy.
                if (player.isCreative() && !packedInCreative)
                    Block.dropResources(state,level,pos,entity,player,stack);
                return true;
            })) return false;
            if (ExperimentalConfig.flag("protection/wrenchLogging", true))
                com.mojang.logging.LogUtils.getLogger().info("Player {} ({}) dismantled {} at {} in {}",
                        player.getName().getString(), player.getUUID(), state, pos, level.dimension());
            if (electric) Wearables.useInstrument(stack, 1000, player);
            else stack.hurtAndBreak(10, player, hand);
            AudioContent.hand(player, "Tools/wrench.ogg");
            return true;
        }
        if (electric && EnergizedItem.charge(stack) < 100) return false;
        if (level.isClientSide()) return true;
        boolean changed = state.getBlock() instanceof LuminatorBlock
                ? level.getBlockEntity(pos) instanceof LuminatorBlock.Lamp lamp && lamp.invert()
                : TransportContent.isPipe(state)
                ? TransportContent.togglePipe(player, pos, target, stack)
                : level.setBlock(pos, state.setValue(property, target), Block.UPDATE_ALL);
        if (!changed) return false;
        if (electric) Wearables.useInstrument(stack, 100, player);
        else if (!precision) stack.hurtAndBreak(1, player, hand);
        AudioContent.hand(player, "Tools/wrench.ogg");
        return true;
    }
}
