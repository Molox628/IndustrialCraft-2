package ic2.port.materials;

/** ItemArmorFluidTank uses 27 durability steps, with damage 1 even at full capacity. */
final class FluidPackBar {
    private FluidPackBar() {}

    private static float fraction(int amount, int capacity) {
        // FluidPack supplies the clamped tank amount. A drained tank has damage 26.
        int damage = 26 - (int) (amount / (double) capacity * 25);
        return (27 - damage) / 27f;
    }

    static int width(int amount, int capacity) {
        return Math.round(13f * fraction(amount, capacity));
    }

    static float hue(int amount, int capacity) {
        return fraction(amount, capacity) / 3f;
    }
}
