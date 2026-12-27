package ic2.port.logic;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/** IC² displays the number and its SI prefix separately, even when the prefix is empty. */
public final class GaugeUnits {
    private static final MathContext PRECISION = new MathContext(4, RoundingMode.HALF_UP);
    private static final String[] PREFIX = { "y", "z", "a", "f", "p", "n", "µ", "m", "",
            "k", "M", "G", "T", "P", "E", "Z", "Y" };

    private GaugeUnits() {}

    public static String amount(long units) {
        return amount((double)units);
    }

    private static String amount(double number) {
        if (number == 0 || !Double.isFinite(number)) return "0 ";
        double magnitude = Math.abs(number);
        int group = (int)Math.floor(Math.log10(magnitude) / 3);
        if (group < -102) { // A double cannot hold the multiplier 10^309.
            var exact = BigDecimal.valueOf(number);
            group = Math.floorDiv(exact.precision() - exact.scale() - 1, 3);
            return exact.movePointLeft(group * 3).round(PRECISION).stripTrailingZeros().toPlainString()
                    + " E" + group * 3;
        }
        // IC² rounds just the fractional part after scaling in binary (10045 EU becomes 10.04 k).
        double scaled = magnitude * (group < 0 ? Math.pow(10, -3 * group) : 1 / Math.pow(10, 3 * group));
        int whole = (int)scaled;
        int decimals = whole < 10 ? 3 : whole < 100 ? 2 : whole < 1000 ? 1 : 0;
        int factor = (int)Math.pow(10, decimals);
        long rounded = whole * factor + Math.round((scaled - whole) * factor);
        String digits = BigDecimal.valueOf(rounded, decimals).stripTrailingZeros().toPlainString();
        String prefix = Math.abs(group) <= 8 ? PREFIX[group + 8] : "E" + (group * 3);
        return (number < 0 ? "-" : "") + digits + " " + prefix;
    }

    public static String energy(long stored, long capacity) {
        return amount(stored) + "/" + amount(capacity) + " EU";
    }

    public static String energy(double stored, long capacity) {
        return amount(stored) + "/" + amount(capacity) + " EU";
    }
}
