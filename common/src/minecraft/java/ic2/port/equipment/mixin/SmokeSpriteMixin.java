package ic2.port.equipment.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import ic2.port.audio.MachineSmoke;
import ic2.port.audio.MachineSprites;
import net.minecraft.client.particle.SmokeParticle;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.core.particles.SimpleParticleType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SmokeParticle.Provider.class)
abstract class SmokeSpriteMixin {
    @ModifyExpressionValue(method = "createParticle(Lnet/minecraft/core/particles/SimpleParticleType;"
            + "Lnet/minecraft/client/multiplayer/ClientLevel;DDDDDDLnet/minecraft/util/RandomSource;)"
            + "Lnet/minecraft/client/particle/Particle;", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/particle/SmokeParticle$Provider;sprites:Lnet/minecraft/client/particle/SpriteSet;"))
    private SpriteSet ic2$smokeFrames(SpriteSet sprites, SimpleParticleType options) {
        return options == MachineSmoke.LOCAL ? MachineSprites.SMOKE.wrap(sprites) : sprites;
    }
}
