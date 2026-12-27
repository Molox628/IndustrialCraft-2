package ic2.port.materials;

import ic2.port.config.ExperimentalConfig;
import ic2.port.logic.MachineHarvest;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;

/** Apply machine salvage before individual blocks attach EU, inventories or pattern data. */
public abstract class IndustrialMachineBlock extends BaseEntityBlock {
    protected IndustrialMachineBlock(Properties properties) { super(properties); }

    @Override protected List<ItemStack> getDrops(BlockState state, LootParams.Builder context) {
        return salvage(state, context, super.getDrops(state, context));
    }

    public static List<ItemStack> salvage(BlockState state, LootParams.Builder context, List<ItemStack> drops) {
        var block = state.getBlock();
        String id = BuiltInRegistries.BLOCK.getKey(block).getPath();
        String replacement = MachineHarvest.ordinaryDrop(id);
        // Portable boxes and metal tanks own their contents in the block item itself.
        if (drops.isEmpty() || MachineHarvest.facing(id) == null || id.endsWith("_storage_box") || id.endsWith("_tank")
                || WrenchItem.dismantling(context.getOptionalParameter(LootContextParams.BLOCK_ENTITY))) return drops;
        var tool = context.getOptionalParameter(LootContextParams.TOOL);
        if (context.getOptionalParameter(LootContextParams.THIS_ENTITY) instanceof Player player) {
            if (id.equals("reactor_redstone_port") && WrenchItem.removingPort(player,
                    context.getOptionalParameter(LootContextParams.ORIGIN))) return drops;
            if (tool != null && tool.is(BuiltInRegistries.ITEM.getValue(MaterialContent.id("wrench_new")))) return drops;
            // Experimental accepts a pickaxe for a casing, never a bare hand.
            if (tool == null || tool.count() == 0 || tool instanceof ItemStack stack && !stack.isCorrectToolForDrops(state))
                return drops.stream().filter(stack -> !stack.is(block.asItem())).toList();
        }
        if (id.equals(replacement) || ExperimentalConfig.flag("balance/ignoreWrenchRequirement", false)) return drops;
        // Respect empty rolls and additional loot. A casing must never inherit the machine's components.
        var result = new ArrayList<>(drops);
        result.replaceAll(stack -> stack.is(block.asItem())
                ? new ItemStack(BuiltInRegistries.ITEM.getValue(MaterialContent.id(replacement)), stack.getCount())
                : stack);
        return result;
    }

    public static Rarity rarity(String id) {
        return switch (id) {
            case "nuke", "nuclear_reactor", "reactor_access_hatch", "reactor_chamber", "reactor_fluid_port",
                 "reactor_redstone_port", "terraformer", "induction_furnace", "uu_assembly_bench", "replicator",
                 "scanner_machine", "personal_chest", "trading_terminal", "chargepad_mfsu", "mfsu",
                 "hv_transformer", "ev_transformer", "chunk_loader", "batch_crafter", "steel_storage_box" -> Rarity.UNCOMMON;
            case "teleporter", "mass_fabricator", "matter_generator" -> Rarity.RARE;
            case "iridium_storage_box" -> Rarity.EPIC;
            default -> Rarity.COMMON;
        };
    }
}
