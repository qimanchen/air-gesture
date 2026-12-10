package local.airgesture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Pure-JVM checks for the grace-period clamping rule and default bounds. */
public class GateConfigTest {

    @Test
    public void defaultGraceIsTenSeconds() {
        assertEquals(10_000L, GateConfig.DEFAULT_GRACE_MS);
    }

    @Test
    public void valuesInsideBoundsPassThrough() {
        assertEquals(0L, GateConfig.clamp(0));
        assertEquals(10_000L, GateConfig.clamp(10_000L));
        assertEquals(600_000L, GateConfig.clamp(600_000L));
    }

    @Test
    public void valuesBelowMinimumClampToZero() {
        assertEquals(0L, GateConfig.clamp(-1));
        assertEquals(0L, GateConfig.clamp(Long.MIN_VALUE));
    }

    @Test
    public void valuesAboveMaximumClampToCeiling() {
        assertEquals(GateConfig.MAX_GRACE_MS, GateConfig.clamp(600_001L));
        assertEquals(GateConfig.MAX_GRACE_MS, GateConfig.clamp(Long.MAX_VALUE));
    }

    @Test
    public void presetsAreSortedWithinBoundsAndIncludeDefault() {
        long[] presets = GateConfig.GRACE_PRESETS_MS;
        assertEquals(0L, presets[0]);
        assertEquals(GateConfig.DEFAULT_GRACE_MS, presets[2]);
        assertEquals(GateConfig.MAX_GRACE_MS, presets[presets.length - 1]);
        for (int i = 1; i < presets.length; i++) {
            assertTrue(presets[i] > presets[i - 1]);
        }
    }
}
