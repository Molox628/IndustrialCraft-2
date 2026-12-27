package ic2.port.equipment.mixin;

import ic2.port.RubberContent;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// Block properties only allow one push reaction for all resin states.
@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class RubberPistonMixin {
    @Shadow protected abstract BlockState asState();

    @Inject(method = "getPistonPushReaction", at = @At("HEAD"), cancellable = true)
    private void ic2$resinHoleBlocksPiston(CallbackInfoReturnable<PushReaction> callback) {
        BlockState state = asState();
        if (state.getBlock() instanceof RubberContent.Wood wood && wood.hasResinHole(state))
            callback.setReturnValue(PushReaction.IMMOVEABLE);
    }
}
