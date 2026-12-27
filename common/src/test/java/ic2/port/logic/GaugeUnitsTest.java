package ic2.port.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class GaugeUnitsTest {
    @ParameterizedTest
    @CsvSource({"0,'0 '", "32,'32 '", "999,'999 '", "1000,1 k", "16000,16 k", "12345,12.35 k",
            "127000,127 k", "999999,1000 k", "1000000,1 M", "2147483647,2.147 G",
            "9223372036854775807,9.223 E"})
    void prefixesAreChosenBeforeRounding(long units, String expected) {
        assertEquals(expected, GaugeUnits.amount(units));
    }

    @Test void energyTooltip() {
        assertEquals("0 /600  EU", GaugeUnits.energy(0,600));
        assertEquals("32 /40 k EU", GaugeUnits.energy(32,40000));
        assertEquals("1.2 M/10 M EU", GaugeUnits.energy(1200000,10000000));
    }

    @Test void fractionalReplicatorChargeUsesFourSignificantFigures() {
        assertEquals("800 m/2 M EU", GaugeUnits.energy((double)0.8f, 2000000));
        assertEquals("200 µ/2 M EU", GaugeUnits.energy(0.0002, 2000000));
        assertEquals("819.2 /2 M EU", GaugeUnits.energy(819.2, 2000000));
        assertEquals("22.11 k/2 M EU", GaugeUnits.energy(22105.6, 2000000));
        assertEquals(GaugeUnits.energy(0, 512000), GaugeUnits.energy(0.0, 512000));
    }

    @Test void binaryRoundingAtSiBoundaries() {
        assertEquals("10.04 k/32 k EU", GaugeUnits.energy(10045, 32000));
        assertEquals("-10.04 k", GaugeUnits.amount(-10045));
        assertEquals("3.342 M/40 M EU", GaugeUnits.energy(3342500, 40000000));
        assertEquals("10.04 k/10.04 k EU", GaugeUnits.energy(10045.0, 10045));
        assertEquals("10.05 k/32 k EU", GaugeUnits.energy(Math.nextUp(10045.0), 32000));
        assertEquals("1 E-27/1  EU", GaugeUnits.energy(1.0005e-27, 1));
    }

    @Test void finiteLimitsAndInvalidReadings() {
        assertEquals("0 /1  EU", GaugeUnits.energy(-0.0, 1));
        for (double value : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
            assertEquals("0 /1  EU", GaugeUnits.energy(value, 1));
        assertEquals("4.9 E-324/1  EU", GaugeUnits.energy(Double.MIN_VALUE, 1));
        assertEquals("22.25 E-309/1  EU", GaugeUnits.energy(Double.MIN_NORMAL, 1));
        assertEquals("179.8 E306/1  EU", GaugeUnits.energy(Double.MAX_VALUE, 1));
        assertEquals("-9.223 E", GaugeUnits.amount(Long.MIN_VALUE));
    }
}
