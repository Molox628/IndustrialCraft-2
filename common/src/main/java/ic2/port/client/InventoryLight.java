package ic2.port.client;

/** Directions for the two fixed-function GUI lights, expressed for packed 26.4 normals. */
public enum InventoryLight {
    BLOCK(false), FOLIAGE(true);

    public record Direction(float x, float y, float z) {}

    private final Direction first;
    private final Direction second;

    InventoryLight(boolean foliage) {
        first = direction(.2, -.7, foliage);
        second = direction(-.2, .7, foliage);
    }

    public Direction first() { return first; }
    public Direction second() { return second; }

    // 0.4 + 0.6 times the sum of both positive projections onto the upper face.
    private static final double TOP = 1.3202657645877909;

    static int litTop(int pixel, int tint) {
        int result = pixel & 0xff000000;
        for (int shift = 0; shift < 24; shift += 8) {
            int channel = (pixel >>> shift) & 255;
            int color = (tint >>> shift) & 255;
            result |= (int) Math.round(channel * Math.min(1, TOP * color / 255)) << shift;
        }
        return result;
    }

    private static Direction direction(double x, double z, boolean foliage) {
        // Original light positions are transformed by Ry(-30) Rx(165).
        double length = Math.sqrt(x*x + 1 + z*z);
        double y = Math.cos(Math.toRadians(165)) - z * Math.sin(Math.toRadians(165));
        double rz = Math.sin(Math.toRadians(165)) + z * Math.cos(Math.toRadians(165));
        double lx = (Math.sqrt(3)*x - rz) / (2*length);
        double ly = y / length;
        double lz = (x + Math.sqrt(3)*rz) / (2*length);

        // Project onto the three visible cube normals after scale(1,-1,1) Rx(30) Ry(225).
        double left = (-2*lx + ly + Math.sqrt(3)*lz) / Math.sqrt(8);
        double right = (2*lx + ly + Math.sqrt(3)*lz) / Math.sqrt(8);
        double top = (-Math.sqrt(3)*ly + lz) / 2;
        if (foliage) {
            // Fixed-function lighting clamps after tinting. The modern shader clamps
            // before tinting, so the GUI leaf model scales its top tint by 25/17.
            // Split the 0.4 ambient component between the two 0.6 diffuse terms.
            top = (top + 1.0/3) * 17/25 - 1.0/3;
        }

        // BufferBuilder truncates normals to signed bytes. Solve the three dot
        // products for (−89,44,77), (89,44,77) and (0,−109,63), each divided by 127.
        double side = 127 * (right + left) / 2;
        double up = 127 * top;
        double det = 44*63 + 77*109;
        return new Direction((float)(127*(right-left)/(2*89)),
                (float)((63*side - 77*up)/det), (float)((109*side + 44*up)/det));
    }
}
