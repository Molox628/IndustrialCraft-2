package ic2.port.rotors;

import java.io.IOException;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static ic2.port.rotors.Rotor.*;
import static ic2.port.rotors.Rotor.Flow.*;
import static ic2.port.rotors.Rotor.Status.*;
import static org.junit.jupiter.api.Assertions.*;

final class RotorMotionTest {
    @Test void visualPhaseFollowsRealElapsedTimeWithoutChangingTheServerClock() {
        var clock = new RotorMotion.VisualClock();
        var mill = RotorMotion.mill(100, 345, 20);
        assertEquals(345, clock.draw(mill, 100, 0, 1000));
        assertEquals(355, clock.draw(mill, 100, 0, 1025));
        assertEquals(5, clock.draw(mill, 100, 0, 1050));
        assertEquals(5, clock.draw(mill, 200, .9f, 1050));
        assertEquals(5, clock.draw(mill, 200, .9f, 2850));
        var stopped = mill.updateMill(false, 0, 202);
        assertEquals(5, clock.draw(stopped, 202, 0, 3000));
        assertEquals(5, clock.draw(stopped, 202, 0, 4000));
        assertEquals(25, clock.draw(mill, 202, .5f, 4050));
        assertEquals(345, mill.angleAt(100, 0));
        var reverse = new RotorMotion(IRON, 7, 0, 0, -5);
        assertEquals(20, clock.draw(reverse, 202, .5f, 4100));
        assertEquals(-10, new RotorMotion.VisualClock().draw(reverse, 2, 0, 4100));
    }

    @Test void firstFrameUsesTheOriginalEpochOnlyOnce() {
        var clock = new RotorMotion.VisualClock(false, 1_800_000_000_000L);
        var mill = RotorMotion.mill(100, 345, 20);
        assertEquals(88f, clock.draw(mill, 100, 0, 1000));
        assertEquals(108f, clock.draw(mill, 100, 0, 1050));
        assertEquals(108f, clock.draw(mill, 999, .75f, 1050));
        assertEquals(345f, mill.angleAt(100, 0));
        assertEquals(192f, new RotorMotion.VisualClock(false, 1_700_000_000_000L).draw(mill, 100, 0, 0));
        var stopped = RotorMotion.mill(100, 345, 0);
        var idle = new RotorMotion.VisualClock(false, 1_800_000_000_000L);
        assertEquals(0f, idle.draw(stopped, 100, 0, 0));
        assertEquals(20f, idle.draw(mill, 101, 0, 50));
        assertEquals(20f, idle.draw(stopped, 102, 0, 100));
        assertEquals(40f, idle.draw(mill, 103, 0, 150));
        assertEquals(120f, idle.draw(mill, 143, 0, 2150));
        assertEquals(345f, new RotorMotion.VisualClock().draw(stopped, 100, 0, 0));
    }

    @Test void eachRotorUsesItsOwnFloatMultiplicationOrder() {
        long epoch = 1_800_000_000_000L;
        var mill = RotorMotion.mill(100, 123, 0).updateMill(false, 5, 100);
        var clock = new RotorMotion.VisualClock(false, epoch);
        assertEquals(272f, clock.draw(mill, 100, 0, 0));
        assertEquals(276f, clock.draw(mill, 100, 0, 50));
        var wind = RotorMotion.restore(IRON, false, 7, 100, 123, 25);
        clock = new RotorMotion.VisualClock(false, epoch);
        assertEquals(200f, clock.draw(wind, 100, 0, 0));
        assertEquals(225f, clock.draw(wind, 100, 0, 50));
        var river = RotorMotion.restore(IRON, true, IRON.diameter(RIVER), 100, 123, -2);
        clock = new RotorMotion.VisualClock(true, epoch);
        assertEquals(-136f, clock.draw(river, 100, 0, 1000));
        assertEquals(-138f, clock.draw(river, 100, 0, 1050));
        var ocean = RotorMotion.restore(IRON, true, IRON.diameter, 100, 123, 5);
        clock = new RotorMotion.VisualClock(true, epoch);
        assertEquals(112f, clock.draw(ocean, 100, 0, 20));
        assertEquals(117f, clock.draw(ocean, 100, 0, 70));
    }

    @Test void ambiguousWindRateRetainsSynchronizedPhase() {
        var clock = new RotorMotion.VisualClock(false, 1_800_000_000_000L);
        var wind = RotorMotion.restore(IRON, false, 7, 100, 123, 16.5f);
        assertEquals(123f, clock.draw(wind, 100, 0, 0));
        assertEquals(139.5f, clock.draw(wind, 101, 0, 50));
    }

    @Test void ambiguousOceanRatesShareOnlyTheFirstPhaseAtThisEpoch() {
        var ocean = RotorMotion.restore(IRON, true, IRON.diameter, 100, 123, -4.7999997f);
        var clock = new RotorMotion.VisualClock(true, 1_800_000_131_072L);
        assertEquals(-0f, clock.draw(ocean, 100, 0, 0));
        assertEquals(50f * (ocean.speed() / 50f), clock.draw(ocean, 101, 0, 50));
    }

    @Test void exactRatesDisambiguateEqualSpeedsWithoutChangingTheTrajectory() {
        var wind = RotorMotion.restore(IRON, false, IRON.diameter, 42, 123, 16.5f);
        float high = .33f, low = Math.nextDown(high);
        assertEquals(16.5f, high * 50f);
        assertEquals(16.5f, low * 50f);
        assertSame(wind, wind.update(IRON, IRON.diameter, low * 50f, 43));
        var clock = new RotorMotion.VisualClock(false, 1_800_000_000_000L);
        assertEquals(16f, clock.draw(wind, 42, 0, 0, high));
        assertEquals(16f + 17f * low, clock.draw(wind, 43, 0, 17, low));
        assertEquals(0f, new RotorMotion.VisualClock(false, 1_800_000_000_000L).draw(wind, 42, 0, 0, low));
        assertEquals(123f, wind.angleAt(42, 0));
    }

    @Test void missingOrInvalidRatesRetainTheOldServerFallback() {
        var wind = RotorMotion.restore(IRON, false, IRON.diameter, 42, 123, 16.5f);
        for (float bad : new float[]{0, -0f, -.33f, .34f, 3f, Float.NaN, Float.NEGATIVE_INFINITY}) {
            assertEquals(0f, wind.checkedRate(false, bad));
            var clock = new RotorMotion.VisualClock(false, 1_800_000_000_000L);
            assertEquals(123f, clock.draw(wind, 42, 0, 0, bad));
            // An already visible rotor must not jump to a new initial phase after the first sample.
            assertEquals(139.5f, clock.draw(wind, 43, 0, 50, .33f));
        }
        assertEquals(0f, RotorMotion.EMPTY.checkedRate(false, .33f));
        assertEquals(0f, RotorMotion.mill(42, 0, 20).checkedRate(false, .4f));
        assertEquals(0f, wind.update(IRON, IRON.diameter, 0, 43).checkedRate(false, .33f));
    }

    @Test void exactWaterRateRetainsDirectionAndTheOrderOfFloatOperations() {
        var clock = new RotorMotion.VisualClock(true, 1_800_000_131_072L);
        var ocean = RotorMotion.restore(IRON, true, IRON.diameter, 42, 123, -4.7999997f);
        assertEquals(-.96f, ocean.checkedRate(true, -.96f));
        assertEquals(0f, ocean.checkedRate(true, .96f));
        assertEquals(-0f, clock.draw(ocean, 42, 0, 0, -.96f));
        assertEquals(-4.8f, clock.draw(ocean, 43, 0, 50, -.96f));
        var reversed = ocean.update(IRON, IRON.diameter, 4.7999997f, 44);
        assertEquals(0f, clock.draw(reversed, 44, 0, 100, .96f));
        var river = RotorMotion.restore(IRON, true, IRON.diameter(RIVER), 42, 123, -4.7999997f);
        assertEquals(-.96f, river.checkedRate(true, -.96f));
        assertEquals(0f, river.checkedRate(true, Math.nextUp(-.96f)));
    }

    @Test void fixedIronBladesUseWindOrWatermillSpeedsAndRetainPhase() {
        var idle=RotorMotion.mill(0,0,0);
        assertEquals(IRON,idle.rotor());
        assertEquals(2,idle.diameter());
        var water=idle.updateMill(false,5,10);
        assertEquals(4f,water.speed());
        assertEquals(42f,water.angleAt(20,.5f));
        var powered=water.updateMill(true,0,20);
        assertEquals(40f,powered.angle());
        assertEquals(20f,powered.speed());
        assertSame(powered,powered.updateMill(true,24,21));
        var stopped=powered.updateMill(false,0,24);
        assertEquals(120f,stopped.angleAt(900,0));
        assertEquals(0f,RotorMotion.mill(1,Float.NaN,Float.POSITIVE_INFINITY).speed());
    }

    @Test void originalSizesWearAndMaterialLimits() {
        assertArrayEquals(new int[]{5, 7, 7, 9, 11}, java.util.Arrays.stream(Rotor.values()).mapToInt(r -> r.diameter).toArray());
        assertArrayEquals(new int[]{10800, 86400, 86400, 172800, 604800},
                java.util.Arrays.stream(Rotor.values()).mapToInt(r -> r.durability).toArray());
        assertFalse(WOOD.acceptsWater());
        for (Rotor rotor : Rotor.values()) {
            assertEquals(rotor != WOOD, rotor.acceptsWater());
            assertEquals(rotor.diameter, rotor.diameter(OCEAN));
            assertEquals(100, rotor.health(0));
            assertEquals(99, rotor.health(1));
            assertEquals(50, rotor.health(rotor.durability / 2));
            assertEquals(0, rotor.health(rotor.durability - 1));
        }
        assertEquals(5, IRON.diameter(RIVER));
        assertEquals(5, BRONZE.diameter(RIVER));
        assertEquals(6, STEEL.diameter(RIVER));
        assertEquals(8, CARBON.diameter(RIVER));
    }

    @Test void windAtThresholdGeneratesAndWearsBeforeTheBladesStartTurning() {
        for (Rotor rotor : Rotor.values()) {
            assertEquals(WEAK, rotor.windStatus(rotor.min - .01));
            assertEquals(0, rotor.wind(rotor.min - .01, 0, 1).wear());
            var atMin = rotor.wind(rotor.min, 0, 1);
            assertEquals(RUNNING, rotor.windStatus(atMin.strength()));
            assertTrue(atMin.ku() > 0);
            assertEquals(1, atMin.wear());
            assertEquals(0, rotor.rotation(WIND, atMin.strength(), false));
            assertEquals(1, rotor.wind(rotor.max, 0, 1).wear());
            assertEquals(4, rotor.wind(rotor.max + .01, 0, 1).wear());
            assertEquals(OVERLOADED, rotor.windStatus(rotor.max + .01));
            assertEquals(50, rotor.rotation(WIND, rotor.min + rotor.max, false));
            assertEquals(100, rotor.rotation(WIND, 1000, false));
        }
    }

    @Test void waterFollowsDirectionShoreAndTide() {
        assertTrue(RIVER.reverse(0, -1, false));
        assertTrue(RIVER.reverse(1, 0, false));
        assertFalse(RIVER.reverse(-1, 0, true));
        assertFalse(RIVER.reverse(0, 1, true));
        assertFalse(OCEAN.reverse(1, 0, false));
        assertTrue(OCEAN.reverse(0, 1, true));
        var river = IRON.water(RIVER, 0, 20, 0, 0, 1);
        assertEquals(-2f, IRON.rotation(RIVER, river.strength(), true));
        assertEquals(1, river.wear());
        var incoming = CARBON.water(OCEAN, 3000, 100, 0, 0, 1);
        var outgoing = CARBON.water(OCEAN, 9000, 100, 0, 0, 1);
        assertEquals(5f, CARBON.rotation(OCEAN, incoming.strength(), false));
        assertEquals(-5f, CARBON.rotation(OCEAN, outgoing.strength(), false));
        assertEquals(5f, CARBON.rotation(OCEAN, outgoing.strength(), true));
        assertEquals(incoming.ku(), outgoing.ku());
        var slack = CARBON.water(OCEAN, 6000, 100, 0, 0, 1);
        assertEquals(0, slack.ku());
        assertEquals(2, slack.wear());
    }

    @Test void joiningMidTurnReversalAndStoppingDoNotResetTheAngle() {
        long epoch = 8_000_000_000L;
        var spinning = RotorMotion.EMPTY.update(IRON, 7, 5, epoch);
        assertEquals(52.5f, spinning.angleAt(epoch + 10, .5f));
        assertSame(spinning, spinning.update(IRON, 7, 5, epoch + 5));
        var reversed = spinning.update(IRON, 7, -3, epoch + 40);
        assertEquals(200f, reversed.angleAt(epoch + 40, 0));
        assertEquals(192.5f, reversed.angleAt(epoch + 42, .5f));
        var joined = RotorMotion.restore(IRON, true, 7, reversed.tick(), reversed.angle(), reversed.speed());
        assertEquals(reversed.angleAt(epoch + 10500, .75f), joined.angleAt(epoch + 10500, .75f));
        var stopped = joined.update(IRON, 7, 0, epoch + 50);
        assertEquals(170f, stopped.angleAt(epoch + 5000, .9f));
        assertSame(RotorMotion.EMPTY, stopped.update(null, 0, 0, epoch + 5000));
    }

    @Test void aStaleSnapshotCannotRequestAnArbitraryMeshOrWaterWheel() {
        assertSame(RotorMotion.EMPTY, RotorMotion.restore(WOOD, true, 5, 0, 0, 1));
        var valid = RotorMotion.restore(STEEL, true, 6, 20, 15, -2);
        assertEquals(6, valid.diameter());
        var invalid = RotorMotion.restore(STEEL, false, 6, 20, Float.NaN, -2);
        assertEquals(9, invalid.diameter());
        assertEquals(0f, invalid.angle());
        assertEquals(0f, invalid.speed());
    }

    @EnabledIfEnvironmentVariable(named = "IC2_ORIGINAL_JAR", matches = ".+")
    @Test void fourBladesUseTheOriginalGuiAndAtlasSizes() throws IOException {
        assertEquals(4, RotorMotion.BLADES.size());
        for (Rotor rotor : Rotor.values())
            imageSize("entity/rotors/" + rotor.material() + "_rotor_model", 32, 256);
        imageSize("gui/guiwindkineticgenerator", 256, 256);
        imageSize("gui/guiwaterkineticgenerator", 256, 256);
    }
    private static void imageSize(String path, int width, int height) throws IOException {
        try (var raw = RotorMotionTest.class.getResourceAsStream("/assets/ic2/textures/" + path + ".png")) {
            assertNotNull(raw, path);
            var image = ImageIO.read(raw);
            assertEquals(width, image.getWidth(), path);
            assertEquals(height, image.getHeight(), path);
        }
    }
}
