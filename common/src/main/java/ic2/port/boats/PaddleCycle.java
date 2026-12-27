package ic2.port.boats;

/** Angles are stored as floats. The stroke increment and the splash window use double precision. */
public final class PaddleCycle {
    static final double STEP = .04;
    private static final float SWEEP = (float)(Math.PI / 8);

    public static boolean splash(float phase) {
        double period = 2 * Math.PI;
        return phase % period <= Math.PI / 4 && (phase + .4) % period >= Math.PI / 4;
    }

    public static float advance(float phase) {
        return (float)(phase + STEP);
    }

    public static float time(float phase, float partial) {
        double start = (double)phase - SWEEP;
        return (float)(start + Math.clamp(partial, 0f, 1f) * (phase - start));
    }

    // The old sine table truncated a float index before wrapping. Modern Mth uses a double index.
    private static float wave(float angle) {
        int sample = (int)(angle * (float)(65536 / (Math.PI * 2))) & 65535;
        return ((float)Math.sin(sample * Math.PI * 2 / 65536) + 1f) * .5f;
    }

    public static float pitch(float time) {
        double low = -(float)(Math.PI / 3);
        return (float)(low + (-(float)(Math.PI / 12) - low) * wave(-time));
    }

    public static float yaw(float time, boolean right) {
        double limit = (float)(Math.PI / 4);
        float angle = (float)(2 * limit * wave(1f - time) - limit);
        return right ? (float)Math.PI - angle : angle;
    }

    private PaddleCycle() {}
}
