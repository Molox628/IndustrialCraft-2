package ic2.port.config;

import dev.architectury.event.EventResult;
import dev.architectury.event.events.common.InteractionEvent;
import ic2.port.logic.RecipePolicy;
import ic2.port.logic.Recipes;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipePropertySet;
import net.minecraft.resources.ResourceKey;
import ic2.port.materials.MaterialContent;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import net.minecraft.world.level.block.Blocks;

/** Fixed outputs are filtered at server recipe load. Do not guess results of dynamic recipes. */
public final class RecipeSettings {
    private RecipeSettings() {}

    public static void register() {
        RecipePolicy.configure((id,name) -> {
            var tag = Identifier.tryParse(name);
            var item = Identifier.tryParse(id);
            return tag != null && item != null && BuiltInRegistries.ITEM.getOptional(item)
                    .map(i -> i.builtInRegistryHolder().is(TagKey.create(Registries.ITEM,tag))).orElse(false);
        });
        // Protect existing saves when importing an old IC2.ini. Disable the vanilla screen and
        // crafting without deleting already placed blocks or altering a player's Ender inventory.
        if (!RecipePolicy.current().enderChest()) InteractionEvent.RIGHT_CLICK_BLOCK.register(
                (player,hand,pos,side) -> player.level().getBlockState(pos).is(Blocks.ENDER_CHEST)
                        ? EventResult.interruptFalse() : EventResult.pass());
    }

    // The hidden recipes in 2.8.222 still match when crafted manually. Forge excluded
    // their ingredients from the recipe book, independently of the optional NEI listing.
    public static boolean secret(RecipeHolder<?> recipe) {
        var key=recipe.id().identifier();
        if (!key.getNamespace().equals("ic2")) return false;
        return switch (key.getPath()) {
            case "nuke","progression/small_iron_dust_hidden","progression/small_iron_dust_hidden_reverse",
                    "vanilla_bucket","vanilla_glowstone_dust","vanilla_gunpowder","vanilla_piston",
                    "vanilla_rail","vanilla_torch","progression/industrial_diamond_exchange",
                    "vanilla_sticky_piston" -> true;
            default -> false;
        };
    }

    public static boolean allowed(RecipeHolder<?> recipe) {
        var policy=RecipePolicy.current();
        String namespace=recipe.id().identifier().getNamespace();
        if (!(recipe.value() instanceof CraftingRecipe) && !namespace.equals("ic2")) return true;
        if (namespace.equals("ic2") && recipe.id().identifier().getPath().equals("special/foreign_copper"))
            return policy.crafting(namespace,"minecraft:copper_block");
        Holder<Item> fixed=null;
        for (var display : recipe.value().display()) {
            var item=switch (display.result()) {
                case SlotDisplay.ItemStackSlotDisplay result -> result.stack().item();
                case SlotDisplay.ItemSlotDisplay result -> result.item();
                default -> null;
            };
            if (item == null || item.value()==Items.AIR || fixed!=null && !fixed.equals(item)) return true;
            fixed=item;
        }
        return fixed==null || policy.crafting(namespace,BuiltInRegistries.ITEM.getKey(fixed.value()).toString());
    }

    public static Map<String,String> smeltingOutputs() {
        if (!RecipePolicy.current().smeltToIc2()) return Map.of();
        return RecipePolicy.equivalents(BuiltInRegistries.ITEM.getTags()
                .filter(tag -> tag.isBound() && RecipePolicy.materialTag(tag.key().location().toString()))
                .map(tag -> tag.stream().map(item -> BuiltInRegistries.ITEM.getKey(item.value()).toString()).toList())
                .toList());
    }

    /** Bridge only fixed one-ingredient smelts. The machine slots cannot represent
     * stack predicates or component patches. Keep the legacy vanilla list intact. */
    public static void bindFurnaces(Iterable<RecipeHolder<?>> entries, Map<String,String> equivalents,
                                    FeatureFlagSet enabled) {
        var additions = new ArrayList<Recipes.Recipe>();
        for (var entry : entries) {
            if (entry.value().getClass() != SmeltingRecipe.class
                    || entry.id().identifier().getNamespace().equals("minecraft")) continue;
            var recipe = (SmeltingRecipe)entry.value();
            if (!(recipe.input().display() instanceof SlotDisplay.TagSlotDisplay tag)
                    || !recipe.input().equals(Ingredient.of(tag.tag()))
                    || !(recipe.display().getFirst().result() instanceof SlotDisplay.ItemStackSlotDisplay display))
                continue;
            var output = display.stack();
            var item = output.item().value();
            if (!output.components().isEmpty() || item == Items.AIR || !item.isEnabled(enabled)
                    || output.count() < 1 || output.count() > item.getDefaultMaxStackSize()
                    || !Float.isFinite(recipe.experience()) || recipe.experience() < 0) continue;
            var product = new Recipes.Stack(BuiltInRegistries.ITEM.getKey(item).toString(), output.count());
            recipe.input().items().forEach(holder -> {
                var input = holder.value();
                if (input == Items.AIR || !input.isEnabled(enabled)) return;
                var source = new Recipes.Stack(BuiltInRegistries.ITEM.getKey(input).toString(),1);
                additions.add(new Recipes.Recipe("electric_furnace",0,source,null,List.of(product),0,recipe.experience()));
            });
        }
        Recipes.bindSmelting(equivalents,additions);
    }

    public static final ResourceKey<RecipePropertySet> FURNACE_INPUT = ResourceKey.create(
            RecipePropertySet.TYPE_KEY, Identifier.fromNamespaceAndPath("ic2", "furnace_input"));

    /** Use the vanilla login/reload packet for the menu's predicted inputs. The server still
     * resolves the full recipe, its output and the XP on every actual operation. */
    public static RecipePropertySet furnaceInputs(FeatureFlagSet enabled) {
        var inputs = new ArrayList<Ingredient>();
        for (Item item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR || !item.isEnabled(enabled)) continue;
            String id = BuiltInRegistries.ITEM.getKey(item).toString();
            String key = MaterialContent.furnaceKey(item.getDefaultInstance(), id);
            if (Recipes.find("electric_furnace", 0, key) != null) inputs.add(Ingredient.of(item));
        }
        return RecipePropertySet.create(inputs);
    }

    public static RecipeHolder<?> convertSmelting(RecipeHolder<?> entry, Map<String,String> outputs) {
        // Subclasses can have custom assembly logic. Never flatten one into a vanilla recipe
        // or silently discard data components attached by another mod.
        if (outputs.isEmpty() || entry.value().getClass()!=SmeltingRecipe.class) return entry;
        var old = (SmeltingRecipe)entry.value();
        if (!(old.display().getFirst().result() instanceof SlotDisplay.ItemStackSlotDisplay display)) return entry;
        var result = display.stack();
        if (!result.components().isEmpty()) return entry;
        var id = outputs.get(BuiltInRegistries.ITEM.getKey(result.item().value()).toString());
        if (id == null) return entry;
        var item = BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
        if (result.count()>item.getDefaultMaxStackSize()) return entry;
        return new RecipeHolder<>(entry.id(),new SmeltingRecipe(new Recipe.CommonInfo(old.showNotification()),
                new AbstractCookingRecipe.CookingBookInfo(old.category(),old.group()),old.input(),
                new ItemStackTemplate(item,result.count()),old.experience(),old.cookingTime()));
    }
}
