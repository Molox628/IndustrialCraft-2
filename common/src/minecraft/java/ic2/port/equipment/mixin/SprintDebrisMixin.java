package ic2.port.equipment.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import ic2.port.transport.BlockDebris;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Entity.class)
abstract class SprintDebrisMixin {
    @WrapWithCondition(method = "spawnSprintParticle", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V"))
    private boolean ic2$sprint(Level level, ParticleOptions options, double x, double y, double z,
                               double dx, double dy, double dz) {
        return !(level instanceof ClientLevel client)
                || !BlockDebris.sprint(client, (Entity)(Object)this, options, x, y, z, dx, dy, dz);
    }
}
