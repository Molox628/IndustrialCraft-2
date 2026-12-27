package ic2.port.equipment.mixin;

import ic2.port.client.InventoryLight;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemModelResolver.class)
abstract class InventoryModelMixin {
    /** Include the lighting in the slot key, even when a foreign item reuses our model. */
    @Inject(method = "updateForTopItem", at = @At("RETURN"))
    private void ic2$markIcon(ItemStackRenderState state, ItemStack stack, ItemDisplayContext context,
                              Level level, ItemOwner owner, int seed, CallbackInfo callback) {
        if (context != ItemDisplayContext.GUI || !(state instanceof TrackingItemStackRenderState)
                || state.isEmpty() || !state.usesBlockLight()) return;
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!id.equals(stack.get(DataComponents.ITEM_MODEL))) return;
        if (id.getNamespace().equals("ic2") || id.getNamespace().equals("minecraft")
                && (id.getPath().equals("copper_ore") || id.getPath().equals("copper_block"))) {
            state.appendModelIdentityElement(id);
            state.appendModelIdentityElement(id.getPath().equals("rubber_leaves")
                    ? InventoryLight.FOLIAGE : InventoryLight.BLOCK);
        }
    }
}
