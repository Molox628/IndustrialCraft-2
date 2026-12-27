package ic2.port.boats;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class PaddleCycleTest {
    @Test void longRowsKeepTheOriginalSplashWindow() {
        int count = 0;
        float phase = 0;
        for (int tick = 1; tick <= 200_000; tick++) {
            boolean hit = PaddleCycle.splash(phase);
            if (hit) count++;
            if (tick == 11 || tick == 110361) assertTrue(hit);
            if (tick == 10 || tick == 89029) assertFalse(hit);
            phase = PaddleCycle.advance(phase);
            if (tick == 5) assertEquals(.2f, phase);
        }
        assertEquals(12738, count);
        assertEquals(8006.5664f, phase);
    }

    @Test void intermediateFramesUseBothOriginalPaddleAngles() {
        float time = PaddleCycle.time(.2f, .5f);
        assertEquals(.0036504567f, time);
        assertEquals(-.65592915f, PaddleCycle.pitch(time));
        assertEquals(.65932393f, PaddleCycle.yaw(time, false));
        float last = PaddleCycle.time(8006.5664f, .9999f);
        assertEquals(-1.0379829f, PaddleCycle.pitch(last));
        assertEquals(3.6982296f, PaddleCycle.yaw(last, true));
    }
}
