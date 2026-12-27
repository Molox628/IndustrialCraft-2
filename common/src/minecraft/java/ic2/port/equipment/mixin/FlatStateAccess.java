package ic2.port.equipment.mixin;

import net.minecraft.client.renderer.item.ItemStackRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ItemStackRenderState.class)
public interface FlatStateAccess {
    @Accessor("activeLayerCount") int ic2$layerCount();
    @Accessor("layers") ItemStackRenderState.LayerRenderState[] ic2$layers();
}
