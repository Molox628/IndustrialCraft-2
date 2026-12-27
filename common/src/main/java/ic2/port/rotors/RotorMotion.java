package ic2.port.rotors;

import java.util.List;

/**
 * A point on the server trajectory, also used when the local initial angle is ambiguous.
 */
public record RotorMotion(Rotor rotor, int diameter, long tick, float angle, float speed) {
    public static final RotorMotion EMPTY = new RotorMotion(null, 0, 0, 0, 0);

    public record Blade(float x, float y, float z) {}
    // KineticGeneratorRotor sets these angles in radians, with a common pivot (-8, 0, 0).
    public static final List<Blade> BLADES = List.of(new Blade(0, -.5f, 0), new Blade(3.1f, .5f, 0),
            new Blade(4.7f, 0, .5f), new Blade(1.5f, 0, -.5f));

    public static RotorMotion restore(Rotor rotor, boolean water, int diameter, long tick, float angle, float speed) {
        if (rotor == null || water && !rotor.acceptsWater()) return EMPTY;
        if (diameter != rotor.diameter && (!water || diameter != rotor.diameter(Rotor.Flow.RIVER)))
            diameter = rotor.diameter;
        if (!Float.isFinite(angle)) angle = 0;
        if (!Float.isFinite(speed) || (water ? Math.abs(speed) > 10f : speed < 0 || speed > 100f)) speed = 0;
        return new RotorMotion(rotor, diameter, tick, angle % 360, speed);
    }

    /** BaseRotorGenerator has a fixed, two-block iron rotor, turning at 0.4 degrees/ms. */
    public static RotorMotion mill(long tick, float angle, float speed) {
        if (!Float.isFinite(angle)) angle=0;
        if (!Float.isFinite(speed) || speed<0 || speed>21) speed=0;
        return new RotorMotion(Rotor.IRON, 2, tick, angle % 360, speed);
    }

    public RotorMotion updateMill(boolean powered, int nearbyWater, long time) {
        float speed=powered ? 20f : 20f * (Math.clamp(nearbyWater,0,26)/25f);
        return update(Rotor.IRON,2,speed,time);
    }

    public float angleAt(long time, float partial) {
        return (float) ((angle + (time - tick + (double) partial) * speed) % 360.0);
    }

    // A nonzero hint is valid only for this exact visual snapshot. Zero means absent.
    float checkedRate(boolean water, float rate) {
        if (rotor == null || diameter == 2 || speed == 0 || !Float.isFinite(rate)
                || Math.abs(rate) > 2 || (!water && rate < 0) || rate * (water ? 5f : 50f) != speed)
            return 0;
        if (water && diameter == rotor.diameter(Rotor.Flow.RIVER)) {
            int distance = Math.round(Math.abs(rate) * 50f);
            if (distance < 20 || distance > 50 || distance / 50f != Math.abs(rate)) return 0;
        }
        return rate;
    }

    /** Local presentation only. The first frame uses IC²'s wall-clock phase when
     * the angle is unambiguous. Further frames use elapsed monotonic time. */
    public static final class VisualClock {
        private final boolean water;
        private final long firstWallMillis;
        private long previousMillis;
        private float angle;
        private boolean initialized;

        public VisualClock() { this(false, 0); }

        VisualClock(boolean water, long firstWallMillis) {
            this.water = water;
            this.firstWallMillis = firstWallMillis;
        }

        public float draw(RotorMotion motion, long time, float partial, long millis) {
            return draw(motion, time, partial, millis, 0);
        }

        float draw(RotorMotion motion, long time, float partial, long millis, float exactRate) {
            if (!initialized) {
                initialized = true;
                float initial = firstWallMillis > 0 ? delta(motion, firstWallMillis, true, exactRate) : Float.NaN;
                angle = Float.isFinite(initial) ? initial % 360f : motion.angleAt(time, partial);
            } else if (motion.speed != 0 && millis > previousMillis) {
                float elapsed = millis - previousMillis;
                float step = firstWallMillis > 0 ? delta(motion, elapsed, false, exactRate) : Float.NaN;
                angle = (angle + (Float.isFinite(step) ? step : elapsed * (motion.speed / 50f))) % 360f;
            }
            previousMillis = millis;
            return angle;
        }

        // Preserve the order of float operations. A lost bit in the rate can move the first
        // frame by several blades when multiplying by milliseconds since 1970.
        private float delta(RotorMotion motion, float elapsed, boolean first, float exactRate) {
            float speed = motion.speed;
            if (speed == 0) return 0;
            if (exactRate != 0 && motion.checkedRate(water, exactRate) != 0)
                return kineticStep(elapsed, exactRate);
            if (motion.diameter == 2) {
                int count = Math.round(speed * 1.25f);
                float factor = count / 25f;
                return count >= 0 && count <= 26 && factor * 20f == speed ? elapsed * .4f * factor : Float.NaN;
            }
            if (water && motion.rotor != null && motion.diameter == motion.rotor.diameter(Rotor.Flow.RIVER)) {
                int distance = Math.round(speed * 10f);
                float rate = distance / 50f;
                return Math.abs(distance) >= 20 && Math.abs(distance) <= 50 && rate * 5f == speed
                        ? elapsed * rate * .1f : Float.NaN;
            }
            float scale = water ? 5f : 50f;
            float rate = speed / scale;
            if (rate * scale != speed) return Float.NaN;
            float step = kineticStep(elapsed, rate);
            float lower = Math.nextDown(rate), upper = Math.nextUp(rate);
            boolean below = lower * scale == speed, above = upper * scale == speed;
            if (!below && !above) return step;
            // Rounding to degrees/tick can merge two rates. Only their initial phase
            // can be shared, and only if both float calculations agree at this epoch.
            if (!first || (below && above)) return Float.NaN;
            float other = kineticStep(elapsed, below ? lower : upper);
            return step % 360f == other % 360f ? step : Float.NaN;
        }

        private float kineticStep(float elapsed, float rate) {
            return water ? elapsed * rate * .1f : elapsed * rate;
        }
    }

    public RotorMotion update(Rotor next, int size, float degreesPerTick, long time) {
        if (next == null) return EMPTY;
        if (next == rotor && size == diameter && speed == degreesPerTick) return this;
        return new RotorMotion(next, size, time, angleAt(time, 0), degreesPerTick);
    }
}
