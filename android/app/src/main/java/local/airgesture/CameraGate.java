package local.airgesture;

import java.util.Set;

/**
 * Pure decision logic for when the camera pipeline is allowed to run. The camera
 * is active only while the screen is interactive AND an allowed app is in the
 * foreground. A disconnected accessibility service fails open so the pre-gate
 * behaviour is preserved; once it is connected, an unresolvable foreground (the
 * launcher and some system windows return a null root node steadily, verified
 * on-device) is treated as non-allowed. The service layer adds streak-based
 * lagging so transient nulls do not bounce the camera. Android-free so every
 * branch is covered by JVM unit tests.
 */
public final class CameraGate {

    public enum State {
        ACTIVE,
        PAUSED_SCREEN_OFF,
        PAUSED_APP_NOT_ALLOWED
    }

    /**
     * Camera actions derived from a new gate decision. SCHEDULE_UNBIND starts the
     * grace countdown; CANCEL_PENDING_UNBIND covers the "detour and back" case where
     * the camera never actually stopped.
     */
    public enum Action {
        BIND,
        UNBIND,
        SCHEDULE_UNBIND,
        CANCEL_PENDING_UNBIND,
        NONE
    }

    public static final class Decision {
        public final State state;
        public final String reason;

        Decision(State state, String reason) {
            this.state = state;
            this.reason = reason;
        }

        public boolean shouldRun() {
            return state == State.ACTIVE;
        }
    }

    private CameraGate() {
    }

    public static Decision decide(boolean screenOn, boolean accessibilityConnected,
                                  String foregroundPackage, Set<String> allowedPackages) {
        if (!screenOn) {
            return new Decision(State.PAUSED_SCREEN_OFF, "screen off");
        }
        if (!accessibilityConnected) {
            return new Decision(State.ACTIVE, "accessibility offline, gate open");
        }
        if (foregroundPackage == null || foregroundPackage.isEmpty()) {
            return new Decision(State.PAUSED_APP_NOT_ALLOWED, "foreground unknown");
        }
        if (allowedPackages != null && allowedPackages.contains(foregroundPackage)) {
            return new Decision(State.ACTIVE, "allowed app: " + foregroundPackage);
        }
        return new Decision(State.PAUSED_APP_NOT_ALLOWED,
                "app not allowed: " + foregroundPackage);
    }

    /**
     * Map a decision onto a camera action given the current runtime state.
     *
     * @param screenOn       current interactive state
     * @param allowed        whether the decision says the foreground is allowed
     * @param cameraBound    whether a camera use case is currently bound
     * @param unbindPending  whether a grace-countdown unbind is already scheduled
     * @param immediate      screen events pass true to bypass the grace period
     */
    /**
     * Grace-expiry reconciliation: a scheduled unbind fires only when the real
     * foreground is not an allowed app. Window events from launcher/systemui can
     * arrive just after an allowed-app event during task transitions and leave a
     * stale non-allowed package as the latest event, so the irreversible unbind is
     * vetoed while an allowed package is actually on top. A null root (launcher and
     * other system windows) confirms the pause, matching the fail-closed rule.
     */
    public static boolean shouldVetoUnbind(String realForegroundPackage,
                                           Set<String> allowedPackages) {
        return realForegroundPackage != null
                && allowedPackages != null
                && allowedPackages.contains(realForegroundPackage);
    }

    public static Action plan(boolean screenOn, boolean allowed, boolean cameraBound,
                              boolean unbindPending, boolean immediate) {
        if (!screenOn) {
            return Action.UNBIND;
        }
        if (allowed) {
            if (!cameraBound) {
                return Action.BIND;
            }
            return unbindPending ? Action.CANCEL_PENDING_UNBIND : Action.NONE;
        }
        if (immediate || !cameraBound) {
            return Action.UNBIND;
        }
        return unbindPending ? Action.NONE : Action.SCHEDULE_UNBIND;
    }
}
