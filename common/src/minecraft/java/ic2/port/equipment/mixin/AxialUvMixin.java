package ic2.port.equipment.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.math.Quadrant;
import ic2.port.client.AxialUv;
import net.minecraft.client.renderer.block.dispatch.ModelState;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.cuboid.CuboidFace;
import net.minecraft.client.resources.model.cuboid.CuboidRotation;
import net.minecraft.client.resources.model.cuboid.FaceBakery;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.Direction;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Bake time only. Keep the loader's material, transparency classification, winding and normals. */
@Mixin(FaceBakery.class)
abstract class AxialUvMixin {
    private static final String BAKE = "bakeQuad(Lnet/minecraft/client/resources/model/ModelBaker;"
            + "Lorg/joml/Vector3fc;Lorg/joml/Vector3fc;Lnet/minecraft/client/resources/model/cuboid/CuboidFace;"
            + "Lnet/minecraft/client/resources/model/sprite/Material$Baked;Lnet/minecraft/core/Direction;"
            + "Lnet/minecraft/client/renderer/block/dispatch/ModelState;Lnet/minecraft/client/resources/model/cuboid/CuboidRotation;"
            + "Lnet/minecraft/core/Direction;I)Lnet/minecraft/client/resources/model/geometry/BakedQuad;";

    @ModifyExpressionValue(method = BAKE, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/resources/model/cuboid/FaceBakery;defaultFaceUV("
                    + "Lorg/joml/Vector3fc;Lorg/joml/Vector3fc;Lnet/minecraft/core/Direction;)"
                    + "Lnet/minecraft/client/resources/model/cuboid/CuboidFace$UVs;"))
    private static CuboidFace.UVs ic2$project(CuboidFace.UVs original, ModelBaker baker, Vector3fc from, Vector3fc to,
            CuboidFace face, Material.Baked texture, Direction side, ModelState state, CuboidRotation rotation) {
        return AxialUv.enabled(face, state, rotation) ? AxialUv.project(from, to, side, state) : original;
    }

    @ModifyExpressionValue(method = BAKE, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/resources/model/cuboid/CuboidFace;rotation()Lcom/mojang/math/Quadrant;"))
    private static Quadrant ic2$rotation(Quadrant original, ModelBaker baker, Vector3fc from, Vector3fc to,
            CuboidFace face, Material.Baked texture, Direction side, ModelState state, CuboidRotation rotation) {
        return original == Quadrant.R0 && AxialUv.enabled(face, state, rotation)
                ? AxialUv.rotation(side, state) : original;
    }
}
