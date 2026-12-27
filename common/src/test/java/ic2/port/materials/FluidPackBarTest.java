package ic2.port.materials;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FluidPackBarTest {
    @Test void fullJetpackAndFoamPackMatchCatalogSlots197And190() {
        for (int capacity : new int[]{30_000, 80_000}) {
            assertEquals(13, FluidPackBar.width(capacity, capacity));
            float hue = FluidPackBar.hue(capacity, capacity);
            assertEquals(26f / 27f / 3f, hue);
            // HSV in the yellow-to-green sector, with full saturation and brightness.
            int red = (int) ((2f - 6f * hue) * 255f);
            assertEquals(0x12ff00, (red << 16) | 0xff00);
        }
    }

    @Test void drainingAndRefillingOnlyChangeTheBarAtTankStepBoundaries() {
        for (int capacity : new int[]{30_000, 80_000}) {
            assertEquals(0, FluidPackBar.width(0, capacity));
            assertEquals(6, FluidPackBar.width(capacity / 2, capacity));
            assertEquals(12, FluidPackBar.width(capacity - 1, capacity));
            int step = capacity / 25;
            for (int level = 1; level <= 25; level++) {
                int boundary = level * step;
                assertEquals(level / 27f / 3f, FluidPackBar.hue(boundary - 1, capacity));
                assertEquals((level + 1) / 27f / 3f, FluidPackBar.hue(boundary, capacity));
            }
        }
    }
}
