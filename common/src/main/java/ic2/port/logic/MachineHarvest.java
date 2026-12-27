package ic2.port.logic;

import ic2.api.energy.Side;

/** Experimental machine defaults. Special interactions such as cables, crops and explosives live elsewhere. */
public final class MachineHarvest {
    private MachineHarvest() {}

    public enum Facing {
        FIXED, HORIZONTAL, EXCEPT_UP, ALL;

        public boolean accepts(Side side) {
            return switch (this) {
                case FIXED -> false;
                case HORIZONTAL -> side != Side.UP && side != Side.DOWN;
                case EXCEPT_UP -> side != Side.UP;
                case ALL -> true;
            };
        }
    }

    /** Null denotes a block outside the machine wrench path. */
    public static Facing facing(String id) {
        return switch (id) {
            case "reactor_chamber", "reactor_access_hatch", "reactor_redstone_port", "reactor_fluid_port",
                 "sorting_machine", "item_buffer_2", "energy_o_mat", "iron_furnace", "personal_chest",
                 "trade_o_mat", "trading_terminal", "wooden_storage_box", "iron_storage_box",
                 "bronze_storage_box", "steel_storage_box", "iridium_storage_box", "bronze_tank",
                 "iron_tank", "steel_tank", "iridium_tank" -> Facing.FIXED;
            case "chargepad_batbox", "chargepad_cesu", "chargepad_mfe", "chargepad_mfsu", "chunk_loader" -> Facing.EXCEPT_UP;
            case "kinetic_generator", "stirling_generator", "electric_heat_generator", "fluid_heat_generator",
                 "rt_heat_generator", "solid_heat_generator", "electric_kinetic_generator", "manual_kinetic_generator",
                 "steam_kinetic_generator", "stirling_kinetic_generator", "batbox", "cesu", "lv_transformer",
                 "coke_kiln_hatch", "coke_kiln_grate", "fluid_distributor", "fluid_regulator",
                 "liquid_heat_exchanger", "pump", "blast_furnace", "fermenter", "mfe", "mv_transformer",
                 "hv_transformer", "ev_transformer", "weighted_fluid_distributor", "weighted_item_distributor",
                 "mfsu", "rci_rsh", "rci_lzh" -> Facing.ALL;
            case "generator", "water_generator", "water_kinetic_generator", "wind_kinetic_generator",
                 "steam_generator", "magnetizer", "electric_furnace", "advanced_miner", "miner", "tank",
                 "industrial_workbench", "geo_generator", "rt_generator", "semifluid_generator", "solar_generator",
                 "wind_generator", "nuclear_reactor", "condenser", "fluid_bottler", "solar_distiller", "item_buffer",
                 "tesla_coil", "canner", "compressor", "extractor", "macerator", "recycler", "solid_canner",
                 "centrifuge", "metal_former", "ore_washing_plant", "crop_harvester", "cropmatron", "electrolyzer",
                 "steam_repressurizer", "teleporter", "terraformer", "block_cutter", "induction_furnace",
                 "mass_fabricator", "uu_assembly_bench", "matter_generator", "pattern_storage", "replicator",
                 "scanner_machine", "batch_crafter", "coke_kiln" -> Facing.HORIZONTAL;
            default -> null;
        };
    }

    public static String ordinaryDrop(String id) {
        return switch (id) {
            case "geo_generator", "rt_generator", "semifluid_generator", "solar_generator", "wind_generator",
                 "nuclear_reactor", "kinetic_generator", "stirling_generator" -> "generator";
            case "teleporter", "terraformer", "block_cutter", "induction_furnace", "mass_fabricator",
                 "uu_assembly_bench", "matter_generator", "pattern_storage", "replicator", "scanner_machine",
                 "batch_crafter", "mfsu", "rci_rsh", "rci_lzh" -> "advanced_machine";
            case "reactor_chamber", "sorting_machine", "condenser", "fluid_bottler", "solar_distiller",
                 "item_buffer", "tesla_coil", "canner", "compressor", "extractor", "macerator", "recycler",
                 "solid_canner", "centrifuge", "metal_former", "ore_washing_plant", "crop_harvester", "cropmatron",
                 "electrolyzer", "steam_repressurizer", "fluid_distributor", "fluid_regulator", "liquid_heat_exchanger",
                 "pump", "blast_furnace", "fermenter", "mfe", "mv_transformer", "hv_transformer", "ev_transformer",
                 "weighted_fluid_distributor", "weighted_item_distributor", "trading_terminal" -> "machine";
            default -> id;
        };
    }
}
