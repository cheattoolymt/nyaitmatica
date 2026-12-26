package fi.dy.masa.litematica.printerplus;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class BuildEstimateTest {
    @Test
    public void waitsForEnoughProgressAndTime() {
        BuildEstimate estimate = new BuildEstimate();
        estimate.reset(0);
        assertEquals(-1, estimate.seconds(19_999, 8, 100));
        assertEquals(-1, estimate.seconds(20_000, 7, 100));
        assertEquals(250, estimate.seconds(20_000, 8, 100));
    }

    @Test
    public void leavesEarlyDelaysOutsideTheRollingWindow() {
        BuildEstimate estimate = new BuildEstimate();
        estimate.reset(0);
        for (int seconds = 5; seconds <= 240; seconds += 5) {
            estimate.sample(seconds * 1000L, Math.max(0, seconds - 120));
        }
        assertEquals(100, estimate.seconds(240_000, 120, 100));
        assertEquals(-1, estimate.seconds(240_000, 120, 0));
    }
}
