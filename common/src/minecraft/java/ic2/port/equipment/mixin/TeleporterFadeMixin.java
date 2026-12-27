package ic2.port.equipment.mixin;

import ic2.port.audio.MachineSprites;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.DustParticleBase;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(DustParticleBase.class)
abstract class TeleporterFadeMixin extends SingleQuadParticle {
    @Shadow @Final private SpriteSet sprites;

    protected TeleporterFadeMixin(ClientLevel level, double x, double y, double z, TextureAtlasSprite sprite) {
        super(level, x, y, z, sprite);
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void ic2$lastTeleporterFrame(CallbackInfo ci) {
        // Old tile -1 sampled a transparent cell for one tick before removal.
        if (age == lifetime && MachineSprites.DUST.active(sprites)) setAlpha(0);
    }
}
