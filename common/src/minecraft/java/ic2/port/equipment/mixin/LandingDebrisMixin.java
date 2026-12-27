package ic2.port.equipment.mixin;

import ic2.port.transport.BlockDebris;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class LandingDebrisMixin {
    // First count read is after ensureRunningOnSameThread, before vanilla expands the burst.
    @Inject(method = "handleParticleEvent", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/network/protocol/game/ClientboundLevelParticlesPacket;count()I"),
            cancellable = true)
    private void ic2$land(ClientboundLevelParticlesPacket packet, CallbackInfo callback) {
        if (BlockDebris.land(((ClientPacketListener)(Object)this).getLevel(), packet)) callback.cancel();
    }
}
