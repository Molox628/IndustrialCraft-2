package ic2.port.equipment.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import ic2.port.client.FlatIcons;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GuiGraphicsExtractor.class)
abstract class FlatIconMixin {
    // At this point the actual model, pose, clip and decorations are still owned by the caller.
    @WrapWithCondition(method = "item(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;"
            + "Lnet/minecraft/world/item/ItemStack;III)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/state/gui/GuiRenderState;addItem("
                    + "Lnet/minecraft/client/renderer/state/gui/GuiItemRenderState;)V"))
    private boolean ic2$draw(GuiRenderState target, GuiItemRenderState item,
                          LivingEntity owner, Level level, ItemStack stack, int x, int y, int seed) {
        return item.x() != x || item.y() != y || !FlatIcons.draw((GuiGraphicsExtractor)(Object)this, item, stack);
    }
}
