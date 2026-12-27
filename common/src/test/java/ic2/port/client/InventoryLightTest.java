package ic2.port.client;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class InventoryLightTest {
    private static double gain(InventoryLight lighting, int x, int y, int z) {
        double gain = .4;
        for (var v : new InventoryLight.Direction[] { lighting.first(), lighting.second() }) {
            gain += .6 * Math.max(0, (v.x()*x + v.y()*y + v.z()*z)/127.0);
        }
        return Math.min(1, gain);
    }

    @Test void visibleCubeFacesMatchTheLegacyRotationAfterBytePacking() {
        for (var mode : InventoryLight.values()) {
            assertEquals(.636575478269, gain(mode, -89,44,77), 1e-6);
            assertEquals(.434702105755, gain(mode, 89,44,77), 1e-6);
        }
        assertEquals(1, gain(InventoryLight.BLOCK, 0,-109,63));
    }

    @Test void tintedTopAppliesLightBeforeQuantizationAndPreservesAlpha() {
        assertEquals(0x80d2ae66, InventoryLight.litTop(0x80ffffff, 0x9f844d));
        assertEquals(0x00e66b16, InventoryLight.litTop(0x00ffffff, 0xae5111));
        assertEquals(0xff808080, InventoryLight.litTop(0xff808080, 0xffffff));
        assertEquals(0xff545454, InventoryLight.litTop(0xff7f7f7f, 0x808080));
    }

    @Test void upperLeafTintRetainsTheUnclippedIntensity() {
        var top = gain(InventoryLight.FOLIAGE, 0,-109,63);
        var mask = new int[] {150,225,100};
        var birch = new int[] {102,153,68};
        for (int c = 0; c < 3; c++) {
            assertEquals(1.3202657645877909 * birch[c], top * mask[c], .0001);
        }
    }
}
