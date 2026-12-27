package ic2.port.logic;

import ic2.port.config.ExperimentalConfig;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;

/** Rezepte disabled IC2 outputs before loading its own recipes. IC2.postInit purged
 * selected non-IC2 crafting recipes independently. Neither list bans the item itself. */
public final class RecipePolicy {
    private static volatile RecipePolicy current = new RecipePolicy("", "", true, false, (id, tag) -> false);
    private final ItemSelection disabled, purged;
    private final BiPredicate<String,String> tags;
    private final boolean coins, enderChest, smeltToIc2;

    public RecipePolicy(String disable, String purge, boolean coins, boolean disableEnderChest,
                        BiPredicate<String,String> tags) {
        this(disable,purge,coins,disableEnderChest,false,tags);
    }

    RecipePolicy(String disable, String purge, boolean coins, boolean disableEnderChest,
                 boolean smeltToIc2, BiPredicate<String,String> tags) {
        disabled = disable.isBlank() ? null : new ItemSelection(disable);
        purged = purge.isBlank() ? null : new ItemSelection(purge);
        this.coins = coins;
        this.enderChest = !disableEnderChest;
        this.smeltToIc2 = smeltToIc2;
        this.tags = tags;
    }

    public static void configure(BiPredicate<String,String> tags) {
        current = new RecipePolicy(ExperimentalConfig.text("recipes/disable",""),
                ExperimentalConfig.text("recipes/purge",""),
                ExperimentalConfig.flag("recipes/allowCoinCrafting", true),
                ExperimentalConfig.flag("balance/disableEnderChest", false),
                ExperimentalConfig.flag("recipes/smeltToIc2Items", false),tags);
    }

    public static RecipePolicy current() { return current; }
    public boolean configured() { return disabled != null || purged != null || !coins || !enderChest || smeltToIc2; }
    public boolean smeltToIc2() { return smeltToIc2; }

    // Broad tags such as c:ingots or c:ores_in_ground/stone do not denote one material.
    // Conflicting equivalents must not turn a mixed material into the wrong metal.
    public static boolean materialTag(String tag) {
        int slash = tag.indexOf('/');
        if (slash < 0 || slash == tag.length()-1 || slash != tag.lastIndexOf('/')) return false;
        return switch (tag.substring(0,slash)) {
            case "c:ingots","c:dusts","c:plates","c:storage_blocks","c:nuggets","c:gems","c:ores",
                    "c:raw_materials","c:crushed_ores","c:purified_ores","c:casings","c:circuits","c:dyes" -> true;
            default -> false;
        };
    }

    public static Map<String,String> equivalents(Iterable<List<String>> groups) {
        var matches = new HashMap<String,String>();
        for (var group : groups) {
            var candidates = group.stream().filter(id -> id.startsWith("ic2:")).distinct().toList();
            if (candidates.isEmpty()) continue;
            var local = candidates.size() == 1 ? candidates.getFirst() : "";
            for (var id : group) if (!id.startsWith("ic2:"))
                matches.merge(id,local,(a,b) -> a.equals(b) ? a : "");
        }
        matches.values().removeIf(String::isEmpty);
        return Map.copyOf(matches);
    }
    public boolean enderChest() { return enderChest; }

    public boolean industrial(String id) {
        return (coins || !id.equals("ic2:coin")) && (disabled == null || !disabled.matches(id,tags));
    }

    public boolean crafting(String namespace, String id) {
        if (namespace.equals("ic2")) return industrial(id);
        return (enderChest || !id.equals("minecraft:ender_chest")) && (purged == null || !purged.matches(id,tags));
    }

    boolean transformation(char origin, String id, String old, int meta) {
        return switch (origin) {
            case 'I' -> (coins || !id.equals("ic2:coin")) &&
                    (disabled == null || !disabled.matches(id,old,meta,tags));
            case 'V' -> (enderChest || !id.equals("minecraft:ender_chest")) &&
                    (purged == null || !purged.matches(id,old,meta,tags));
            default -> true;
        };
    }

    boolean machine(Recipes.Recipe recipe) {
        // TileEntityCanner.init registers these directly, bypassing Rezepte's output list.
        if (recipe.machine().equals("canner")) return true;
        if (disabled == null && coins) return true;
        for (var output : recipe.outputs()) if (!industrial(output.id())) return false;
        return true;
    }
}
