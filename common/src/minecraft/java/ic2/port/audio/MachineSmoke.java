package ic2.port.audio;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;

/** Local options only. Renderer, distance checks and particle limits still use minecraft:smoke. */
public final class MachineSmoke extends SimpleParticleType {
    public static final MachineSmoke LOCAL = new MachineSmoke();

    private MachineSmoke() { super(false); }

    @Override public SimpleParticleType getType() { return ParticleTypes.SMOKE; }
}
