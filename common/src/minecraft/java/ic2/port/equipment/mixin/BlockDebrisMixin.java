package ic2.port.equipment.mixin;

import ic2.port.transport.BlockDebris;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
abstract class BlockDebrisMixin {
    // This point follows vanilla filtering and NeoForge's optional addDestroyEffects hook.
    @Inject(method = "addDestroyBlockEffect", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;getShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/shapes/VoxelShape;"),
            cancellable = true)
    private void ic2$destroyDebris(BlockPos pos, BlockState state, CallbackInfo callback) {
        if (BlockDebris.destroy((ClientLevel)(Object)this, pos, state)) callback.cancel();
    }

    // Only the particle pass. The enclosing method has already handled the hit sound.
    @Inject(method = "addBreakingParticles", at = @At("HEAD"), cancellable = true)
    private void ic2$hitDebris(BlockPos pos, Direction side, BlockState state, CallbackInfo callback) {
        if (BlockDebris.hit((ClientLevel)(Object)this, pos, side, state)) callback.cancel();
    }
}
