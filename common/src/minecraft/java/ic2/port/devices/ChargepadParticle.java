package ic2.port.devices;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT;

/** The charging column is sampled once per loaded pad tick, independently of random block animations. */
public final class ChargepadParticle extends SingleQuadParticle {
    // Same visible pixels as the first cell of the old vanilla particle sheet.
    private static final Identifier DOT = Identifier.withDefaultNamespace("generic_0");

    public static void register() {
        DeviceContent.padParticles = (world, pos, state, tile) -> {
            if (!(world instanceof ClientLevel level)) return;
            var random = level.getRandom();
            if (random.nextInt(8) != 0 || !state.getValue(LIT)) return;
            var client = Minecraft.getInstance();
            if (level != client.level) return;
            var dot = client.getAtlasManager().getAtlasOrThrow(AtlasIds.PARTICLES).getSprite(DOT);
            for (int i = 0; i < 20; i++) {
                client.particleEngine.add(new ChargepadParticle(level, pos.getX() + random.nextFloat(),
                        pos.getY() + .9f + random.nextFloat(), pos.getZ() + random.nextFloat(), dot));
            }
        };
    }

    private ChargepadParticle(ClientLevel level, double x, double y, double z, TextureAtlasSprite dot) {
        super(level, x, y, z, dot);
        setSize(.02f, .02f);
        setColor(.2f, .2f, 1);
        setAlpha(.6f);
        quadSize *= .5f + .6f * random.nextFloat();
        setLifetime(60);
    }

    @Override public void tick() {
        xo = x;
        yo = y;
        zo = z;
        // The 2.8.222 particle still moves on the expiry tick. No drift or velocity damping.
        move(0, .02f, 0);
        if (++age > lifetime) remove();
    }

    @Override protected Layer getLayer() { return Layer.TRANSLUCENT; }
}
