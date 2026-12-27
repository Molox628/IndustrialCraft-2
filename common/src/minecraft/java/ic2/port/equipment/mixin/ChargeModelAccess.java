package ic2.port.equipment.mixin;

import java.util.List;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.model.BlockStateModelWrapper;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(BlockStateModelWrapper.class)
public interface ChargeModelAccess {
    @Accessor("model") BlockStateModel ic2$chargeGeometry();
    @Accessor("transformation") Matrix4fc ic2$chargeTransform();
    @Accessor("tints") List<BlockTintSource> ic2$chargeTints();
}
