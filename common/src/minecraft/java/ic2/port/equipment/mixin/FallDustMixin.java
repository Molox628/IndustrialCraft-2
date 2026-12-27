package ic2.port.equipment.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import ic2.port.materials.ConstructionWall;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
abstract class FallDustMixin {
    // This local only sizes the cloud before the normal landing hook. Damage is calculated
    // separately by Entity.checkFallDamage with the original distance and attributes.
    @ModifyExpressionValue(method = "checkFallDamage", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/Mth;floor(D)I"))
    private int ic2$dustPower(int original, boolean grounded, BlockState state, BlockPos support) {
        if (original < 0 || original >= 35 || !state.hasBlockEntity()
                || !(state.getBlock() instanceof PipeBlock || state.getBlock() instanceof ConstructionWall)
                || !BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("ic2")) return original;
        LivingEntity entity = (LivingEntity)(Object)this;
        if (entity.getAttributeValue(Attributes.SAFE_FALL_DISTANCE) != 3.0) return original;
        // The original uses the float distance, without the epsilon added by calculateFallPower.
        int legacy = (int)Math.ceil((float)entity.fallDistance - 3.0f);
        return legacy == original + 1 ? legacy : original;
    }
}
