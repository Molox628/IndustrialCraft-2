package ic2.port.equipment.mixin;

import net.minecraft.client.renderer.item.CuboidItemModelWrapper;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(CuboidItemModelWrapper.class)
public interface FlatModelAccess {
    @Accessor("itemQuads") ItemQuads ic2$quads();
}
