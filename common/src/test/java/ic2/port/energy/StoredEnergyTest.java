package ic2.port.energy;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StoredEnergyTest {
    @Test void oldAndMalformedFractionsCannotIncreaseTheEnergyBalance() {
        for (double invalid : new double[]{0, -0.5, 1, 2, Double.POSITIVE_INFINITY, Double.NaN})
            assertEquals(0, StoredEnergy.fraction(4, invalid, 5));
        assertEquals(0, StoredEnergy.fraction(-1, .5, 5));
        assertEquals(0, StoredEnergy.fraction(5, .5, 5));
        assertEquals(0, StoredEnergy.room(4, .8, 5));
        assertEquals(1, StoredEnergy.room(3, .8, 5));
        assertEquals(1, StoredEnergy.room(4, 0, 5));
        assertTrue(StoredEnergy.total(39_999_999, Math.nextDown(1d)) < 40_000_000);
    }

    @Test void noPartialFuelAndNoUnrepresentableTransfer() {
        for (int value : new int[]{800, 1200, 16000}) {
            assertEquals(0, StoredEnergy.disposable(value, value - .2));
            assertEquals(value, StoredEnergy.disposable(value, value));
            assertEquals(value, StoredEnergy.disposable(value, value + 1));
        }
        assertEquals(.8, StoredEnergy.movable(.8, 0, 10_000, 100));
        assertEquals(100, StoredEnergy.movable(800.8, 0, 10_000, 100));
        assertEquals(.2, StoredEnergy.movable(100, 3999999.8, 4000000, 100), 1e-9);
        assertEquals(0, StoredEnergy.movable(1e-15, 1000, 10000, 100));
        assertEquals(0, StoredEnergy.movable(Double.NaN, 0, 10000, 100));
        assertEquals(0, StoredEnergy.movable(100, 0, 10000, -1));
        assertEquals(800.8000000000001 + .798, StoredEnergy.credit(800, .8000000000000682, 10000, 798));
        assertThrows(IllegalArgumentException.class, () -> StoredEnergy.credit(9, .8, 10, 2000));
    }

    @Test void signedMenuWordsCarryTheSameDoubleAsTheItem() {
        for (double value : new double[]{0, .8, 800.8000000000001, 640.64, 39_999_999.8}) {
            int whole = (int)value;
            assertEquals(value, StoredEnergy.fromMenu(whole, 40_000_000,
                    i -> (short)StoredEnergy.word(value - whole, i)));
        }
    }

    @Test void comparatorsAndRedstoneTestTheActualCharge() {
        assertEquals(0, StoredEnergy.comparator(2666, 0, 40000));
        assertEquals(1, StoredEnergy.comparator(2666, .8, 40000));
        assertFalse(PowerUnit.redstoneOutput(2, 32, 40000, 32));
        assertTrue(PowerUnit.redstoneOutput(2, 32.8, 40000, 32));
        assertFalse(PowerUnit.outputEnabled(6, true, 39360, 40000, 32));
        assertTrue(PowerUnit.outputEnabled(6, true, 39360.8, 40000, 32));
    }

    @Test void wholePacketsNeverSpendTheRemainderOrOverfillStorage() {
        for (var kind : PowerUnit.Kind.values()) {
            var unit = new PowerUnit(kind);
            unit.restore(kind.capacity - 2, 0, .8);
            if (kind.transformer) {
                assertEquals(0, unit.fraction());
                continue;
            }
            assertEquals(1, unit.demandedEu());
            unit.insertEu(1);
            assertEquals(0, unit.demandedEu());
            assertThrows(IllegalArgumentException.class, () -> unit.insertEu(1));
            unit.cycleMode();
            unit.extractEu(kind.capacity - 1);
            assertThrows(IllegalArgumentException.class, () -> unit.extractEu(1));
            assertEquals(.8, unit.fraction());
            assertEquals(kind.capacity - 1, unit.demandedEu());
            unit.restore(10, 0);
            assertEquals(0, unit.fraction());
        }
    }
}
