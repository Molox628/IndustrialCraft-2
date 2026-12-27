package ic2.port.equipment.mixin;

import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.client.resources.model.cuboid.ItemTransform;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ItemStackRenderState.LayerRenderState.class)
public interface FlatLayerAccess {
    @Accessor("quads") ItemQuads ic2$quads();
    @Accessor("specialRenderer") SpecialModelRenderer<?> ic2$renderer();
    @Accessor("localTransform") Matrix4f ic2$localTransform();
    @Accessor("itemTransform") ItemTransform ic2$itemTransform();
    @Accessor("foilType") ItemStackRenderState.FoilType ic2$foil();
    @Accessor("tintLayers") IntList ic2$tints();
}
