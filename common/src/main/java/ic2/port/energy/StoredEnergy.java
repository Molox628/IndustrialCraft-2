package ic2.port.energy;

/** Fractional EU survive item transfers. The transport API only accepts and sends whole EU. */
public final class StoredEnergy {
    private StoredEnergy() {}

    /** Vanilla menu data transmits signed 16-bit words. */
    public static int word(double remainder, int index) {
        return (int)(Double.doubleToLongBits(remainder) >>> (16 * index)) & 0xffff;
    }

    public static double fromMenu(int whole, int capacity, java.util.function.IntUnaryOperator word) {
        long bits = 0;
        for (int i = 0; i < 4; i++) bits |= (word.applyAsInt(i) & 0xffffL) << (16 * i);
        return total(whole, fraction(whole, Double.longBitsToDouble(bits), capacity));
    }

    public static double fraction(int whole, double remainder, int capacity) {
        return whole >= 0 && whole < capacity && remainder > 0 && remainder < 1 ? remainder : 0;
    }

    public static int room(int whole, double remainder, int capacity) {
        return Math.max(0, capacity - whole - (remainder > 0 ? 1 : 0));
    }

    /** Reject a transfer if either side would round back to its old balance. */
    public static double movable(double source, double target, int capacity, double limit) {
        if (!(source > 0) || !Double.isFinite(source) || !(target >= 0) || !(limit > 0)) return 0;
        double amount = Math.min(Math.min(source, limit), capacity - target);
        return amount > 0 && target + amount > target && source - amount < source ? amount : 0;
    }

    public static int disposable(int nominal, double room) {
        return nominal > 0 && nominal <= room ? nominal : 0;
    }

    /** Keep repeated milli-EU packets on the same lattice. Preserve non-grid drop fractions. */
    public static double credit(int whole, double fraction, int capacity, long milliEu) {
        if (milliEu <= 0 || milliEu > room(whole, fraction, capacity) * 1000L)
            throw new IllegalArgumentException("Invalid grid credit");
        double stored = total(whole, fraction);
        long scaled = Math.round(stored * 1000);
        if (stored == scaled / 1000.0) return (scaled + milliEu) / 1000.0;
        return stored + milliEu / 1000.0;
    }

    public static int comparator(int whole, double remainder, int capacity) {
        return Math.min((int)(total(whole, remainder) * 15 / capacity), 15);
    }

    public static double total(int whole, double remainder) {
        // An almost full fractional EU can round up when added to a large integer.
        return Math.min(whole + remainder, Math.nextDown(whole + 1.0));
    }
}
