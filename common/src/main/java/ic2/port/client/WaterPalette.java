package ic2.port.client;

/** Colour transform for the four aligned, still 2.8.222 fluid strips. */
final class WaterPalette {
    private WaterPalette() {}

    static int water(int distilled, int hot, int biomass, int creosote) {
        // The distilled mask is lightened towards white by 63/640. Inverting it
        // alone loses one level where two input values quantize to the same byte.
        // Resolve those rounding boundaries from the same wave in the other
        // three palettes. Coefficients were measured on the 2.8.222 assets.
        int red = Math.floorDiv(19 * red(distilled) + 2 * (red(hot) - red(creosote))
                + green(biomass) - 440, 20);
        int green = green(distilled) + Math.floorDiv(5 * (green(biomass) - red(biomass))
                + red(creosote) - 953, 34);
        int blue = ((distilled & 255) * 640 - 63 * 255 + 288) / 577;
        if (!matches(red, red(distilled)) || !matches(green, green(distilled))
                || !matches(blue, distilled & 255))
            throw new IllegalArgumentException("Unrecognized IC2 water palette");
        return (distilled & 0xff000000) | red << 16 | green << 8 | blue;
    }

    private static boolean matches(int value, int sample) {
        return value >= 0 && value <= 255 && (577 * value + 63 * 255 + 320) / 640 == sample;
    }

    private static int red(int argb) { return argb >>> 16 & 255; }
    private static int green(int argb) { return argb >>> 8 & 255; }
}
