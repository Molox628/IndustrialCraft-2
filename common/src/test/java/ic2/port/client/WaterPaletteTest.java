package ic2.port.client;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WaterPaletteTest {
    @Test void maskAlphaIsIndependentOfTheCompanionMaterials() {
        for (int alpha : new int[]{0, 1, 128, 254, 255}) {
            int mask = alpha << 24;
            assertEquals(mask | 0x354ff4,
                    WaterPalette.water(mask | 0x4960f5, 0x42f4ee, 0x3e7e29, 0x423d0b));
        }
    }

    @Test void inconsistentMaterialsCannotSilentlyWrapColourChannels() {
        assertThrows(IllegalArgumentException.class, () -> WaterPalette.water(0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> WaterPalette.water(-1, -1, -1, -1));
    }
}
