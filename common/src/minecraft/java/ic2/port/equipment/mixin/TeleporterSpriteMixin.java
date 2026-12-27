package ic2.port.equipment.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import ic2.port.audio.TeleporterDust;
import ic2.port.audio.MachineSprites;
import net.minecraft.client.particle.DustParticle;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.core.particles.DustParticleOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(DustParticle.Provider.class)
abstract class TeleporterSpriteMixin {
    @ModifyExpressionValue(method = "createParticle(Lnet/minecraft/core/particles/DustParticleOptions;"
            + "Lnet/minecraft/client/multiplayer/ClientLevel;DDDDDDLnet/minecraft/util/RandomSource;)"
            + "Lnet/minecraft/client/particle/Particle;", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/particle/DustParticle$Provider;sprites:Lnet/minecraft/client/particle/SpriteSet;"))
    private SpriteSet ic2$teleporterFrames(SpriteSet sprites, DustParticleOptions options) {
        return options instanceof TeleporterDust ? MachineSprites.DUST.wrap(sprites) : sprites;
    }
}
