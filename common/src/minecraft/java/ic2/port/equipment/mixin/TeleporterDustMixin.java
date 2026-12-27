package ic2.port.equipment.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import ic2.port.audio.TeleporterDust;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.DustParticle;
import net.minecraft.core.particles.DustParticleOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(DustParticle.class)
abstract class TeleporterDustMixin {
    // Reuse the red channel's own draw and the brightness shared with green and blue.
    @ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/particle/DustParticle;randomizeColor(FF)F"))
    private float ic2$teleporterRed(float red, ClientLevel level, double x, double y, double z,
            double vx, double vy, double vz, DustParticleOptions options) {
        return options instanceof TeleporterDust ? TeleporterDust.red(red) : red;
    }
}
