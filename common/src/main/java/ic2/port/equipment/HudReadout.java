package ic2.port.equipment;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/** Shared readout arithmetic for GuiOverlayer. */
final class HudReadout {
    private static final MathContext PRECISION = new MathContext(3, RoundingMode.HALF_UP);
    private static final String[] PREFIX = {"y", "z", "a", "f", "p", "n", "µ", "m", "", "k", "M", "G"};

    static int percent(int amount, int capacity) {
        return capacity <= 0 ? -1 : Math.clamp((100L * amount) / capacity, 0, 100);
    }

    /** The original electric tooltip uses three significant digits for each side of the fraction. */
    static String charge(double amount, int capacity) {
        return quantity(amount) + "/" + quantity(capacity) + " EU";
    }

    private static String quantity(double value) {
        if (!(value > 0) || !Double.isFinite(value)) return "0 ";
        var number = BigDecimal.valueOf(value);
        int unit = Math.floorDiv(number.precision() - number.scale() - 1, 3);
        String prefix = unit < -8 || unit > 3 ? "E" + (unit * 3) : PREFIX[unit + 8];
        return number.scaleByPowerOfTen(-unit * 3).round(PRECISION).stripTrailingZeros().toPlainString() + " " + prefix;
    }

    private HudReadout() {}
}
