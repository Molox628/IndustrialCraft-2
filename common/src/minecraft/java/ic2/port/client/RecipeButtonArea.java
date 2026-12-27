package ic2.port.client;

import mezz.jei.api.gui.builder.ITooltipBuilder;
import mezz.jei.api.gui.handlers.IGuiClickableArea;
import mezz.jei.api.recipe.IFocusFactory;
import mezz.jei.api.recipe.types.IRecipeType;
import mezz.jei.api.runtime.IRecipesGui;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;

/** JEI-only adapter. Keep GuiElement.contains' inclusive endpoints for actual IC2 RecipeButtons. */
record RecipeButtonArea(IGuiClickableArea link, boolean tooltip) implements IGuiClickableArea {
    static RecipeButtonArea button(int x, int y, int width, int height, IRecipeType<?> type) {
        // JEI's MathUtil.contains tests doubles against a half-open area, unlike Rect2i.contains.
        return new RecipeButtonArea(IGuiClickableArea.createBasic(x,y,width+1,height+1,type),true);
    }

    /** Retain the port's shortcut without covering the machine's own heat tooltip. */
    static RecipeButtonArea shortcut(int x, int y, int width, int height, IRecipeType<?> type) {
        return new RecipeButtonArea(IGuiClickableArea.createBasic(x,y,width,height,type),false);
    }

    @Override public Rect2i getArea() { return link.getArea(); }
    @Override public boolean isTooltipEnabled() { return tooltip; }
    @Override public void getTooltip(ITooltipBuilder builder) {
        if (!tooltip) return;
        var language=Language.getInstance();
        String key=language.has("ic2.jei.recipes") ? "ic2.jei.recipes"
                : language.has("jei.config.client.recipes") ? "jei.config.client.recipes" : "jei.tooltip.show.recipes";
        builder.add(Component.translatable(key));
    }
    @Override public void onClick(IFocusFactory factory, IRecipesGui recipes) {
        link.onClick(factory,recipes);
    }
}
