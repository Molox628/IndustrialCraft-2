package ic2.port.audio;

import net.minecraft.core.particles.DustParticleOptions;

/** Local-only marker. The stock dust factory still chooses the lifetime, motion and channel variations. */
public final class TeleporterDust extends DustParticleOptions {
    TeleporterDust(boolean green) {
        // Ask the factory to randomize the magnitude of the legacy -1 red input.
        super(green ? 0xffff00 : 0xff00ff, 1);
    }

    /** 1.12.2 truncated negative floats towards zero, then wrote the low byte to COLOR_4UB. */
    public static float red(float magnitude) {
        return ((int)(-magnitude * 255f) & 255) / 255f;
    }
}
