package local.airgesture;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * User-tunable power-gate settings. The only knob today is the pause grace period:
 * after the foreground leaves an allowed app, the camera keeps running for this long
 * so a short detour (reply to a message, check a notification) and coming back costs
 * no camera rebind. Zero restores the immediate-unbind behaviour. The clamping rule
 * is Android-free and covered by JVM unit tests.
 */
public final class GateConfig {
    private static final String PREFS_NAME = "air_gesture_gate";
    private static final String KEY_GRACE_MS = "pause_grace_ms";

    public static final long DEFAULT_GRACE_MS = 10_000L;
    public static final long MIN_GRACE_MS = 0L;
    public static final long MAX_GRACE_MS = 600_000L;

    /** Preset chips shown on the control screen; 0 means immediate unbind. */
    public static final long[] GRACE_PRESETS_MS = {
            0L, 5_000L, 10_000L, 30_000L, 60_000L, 180_000L, 300_000L, 600_000L
    };

    private final SharedPreferences prefs;

    public GateConfig(Context context) {
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public long graceMs() {
        return clamp(prefs.getLong(KEY_GRACE_MS, DEFAULT_GRACE_MS));
    }

    public void setGraceMs(long value) {
        prefs.edit().putLong(KEY_GRACE_MS, clamp(value)).apply();
    }

    static long clamp(long value) {
        if (value < MIN_GRACE_MS) {
            return MIN_GRACE_MS;
        }
        if (value > MAX_GRACE_MS) {
            return MAX_GRACE_MS;
        }
        return value;
    }
}
