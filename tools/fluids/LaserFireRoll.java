package ic2test.cells;

import net.minecraft.util.RandomSource;

/** Active only during the probe's synchronous projectile ticks on its own server thread. */
public final class LaserFireRoll implements AutoCloseable {
    private static final ThreadLocal<LaserFireRoll> current = new ThreadLocal<>();
    private final int value;
    private int calls;

    LaserFireRoll(int value) {
        if (value<0 || value>=10 || current.get()!=null) throw new AssertionError("Invalid laser roll");
        this.value=value;
        current.set(this);
    }

    public static int nextInt(RandomSource source,int bound) {
        var roll=current.get();
        if (roll==null) return source.nextInt(bound);
        if (bound!=10 || ++roll.calls!=1) throw new AssertionError("Unexpected laser roll "+bound+"/"+roll.calls);
        return roll.value;
    }

    void verify(int expected,String label) {
        if (calls!=expected) throw new AssertionError(label+" expected "+expected+" fire rolls, got "+calls);
    }

    @Override public void close() {
        current.remove();
    }
}
