package ic2.port.equipment.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import ic2.port.audio.OneShot;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Apply the listener's audio settings to IC2's own vanilla sound packets. */
@Mixin(ClientLevel.class)
abstract class ClientSoundMixin {
    // ClientLevel plays mining hits directly through SoundManager. Filter only the
    // selected hit event, without resolving modded block sounds a second time.
    @ModifyExpressionValue(method="playBreakingSound", at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/block/sounds/BlockSoundSet;hitSound()Ljava/util/Optional;"))
    private Optional<Holder<SoundEvent>> ic2$wrenchHit(Optional<Holder<SoundEvent>> event,
                                                      BlockPos pos, BlockState state) {
        if (event.isPresent() && event.get().value().location().getPath().endsWith(".hit")
                && OneShot.wrenchSound((ClientLevel)(Object)this, pos, false)) return Optional.empty();
        return event;
    }

    @Inject(method="playLocalSound(DDDLnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FFZ)V",
            at=@At("HEAD"), cancellable=true)
    private void ic2$toolSound(double x, double y, double z, SoundEvent event, SoundSource source,
                            float volume, float pitch, boolean delayed, CallbackInfo callback) {
        var level = (ClientLevel)(Object)this;
        // A mod can also send the original neutral hit directly. Ordinary
        // BLOCKS hits outside playBreakingSound must remain untouched.
        if (source == SoundSource.NEUTRAL && event.location().getPath().endsWith(".hit")) {
            if (OneShot.wrenchSound(level, BlockPos.containing(x, y, z), false)) callback.cancel();
            return;
        }
        if (source != SoundSource.BLOCKS || !event.location().getPath().endsWith(".break")) return;
        if (OneShot.drillBreak(level, x, y, z)
                || OneShot.wrenchSound(level, BlockPos.containing(x, y, z), true)) callback.cancel();
    }

    @Inject(method="playSeededSound(Lnet/minecraft/world/entity/Entity;DDDLnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V",
            at=@At("HEAD"), cancellable=true)
    private void ic2$oneShot(Entity recipient, double x, double y, double z, Holder<SoundEvent> event,
                             SoundSource source, float volume, float pitch, long seed, CallbackInfo callback) {
        if (event.kind() != Holder.Kind.DIRECT || volume != 1 || pitch != 1) return;
        var client = Minecraft.getInstance();
        if (recipient != null && recipient == client.player
                && OneShot.receive(client.getSoundManager(), event.value(), source, x, y, z, seed))
            callback.cancel();
    }
}
