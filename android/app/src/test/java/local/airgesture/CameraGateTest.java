package local.airgesture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Collections;
import java.util.Set;

/**
 * Pure-JVM checks for the camera run/pause decision. The Android assembly
 * (screen receiver, foreground polling, CameraX bind/unbind) is verified on-device.
 */
public class CameraGateTest {

    private static final Set<String> ALLOWED = Set.of(AppScope.PKG_HONGGUO, AppScope.PKG_BILIBILI);

    @Test
    public void screenOffPausesRegardlessOfForeground() {
        CameraGate.Decision d = CameraGate.decide(
                false, true, AppScope.PKG_HONGGUO, ALLOWED);
        assertEquals(CameraGate.State.PAUSED_SCREEN_OFF, d.state);
        assertFalse(d.shouldRun());
    }

    @Test
    public void allowedAppRunsWhenScreenOn() {
        CameraGate.Decision d = CameraGate.decide(
                true, true, AppScope.PKG_BILIBILI, ALLOWED);
        assertEquals(CameraGate.State.ACTIVE, d.state);
        assertTrue(d.shouldRun());
    }

    @Test
    public void nonAllowedAppPauses() {
        CameraGate.Decision d = CameraGate.decide(
                true, true, AppScope.PKG_DOUYIN, ALLOWED);
        assertEquals(CameraGate.State.PAUSED_APP_NOT_ALLOWED, d.state);
        assertFalse(d.shouldRun());
    }

    @Test
    public void emptyAllowListPausesForAnyKnownApp() {
        CameraGate.Decision d = CameraGate.decide(
                true, true, AppScope.PKG_HONGGUO, Collections.emptySet());
        assertEquals(CameraGate.State.PAUSED_APP_NOT_ALLOWED, d.state);
    }

    @Test
    public void nullAllowListFailsClosedForKnownApp() {
        CameraGate.Decision d = CameraGate.decide(
                true, true, AppScope.PKG_HONGGUO, null);
        assertEquals(CameraGate.State.PAUSED_APP_NOT_ALLOWED, d.state);
    }

    @Test
    public void disconnectedAccessibilityFailsOpen() {
        CameraGate.Decision d = CameraGate.decide(
                true, false, null, ALLOWED);
        assertEquals(CameraGate.State.ACTIVE, d.state);
        assertTrue(d.shouldRun());
    }

    @Test
    public void unknownForegroundPausesWhenAccessibilityConnected() {
        // The launcher returns a null root node steadily; that must pause, not fail open.
        CameraGate.Decision blank = CameraGate.decide(true, true, "", ALLOWED);
        CameraGate.Decision nullPkg = CameraGate.decide(true, true, null, ALLOWED);
        assertEquals(CameraGate.State.PAUSED_APP_NOT_ALLOWED, blank.state);
        assertEquals(CameraGate.State.PAUSED_APP_NOT_ALLOWED, nullPkg.state);
    }

    @Test
    public void reasonNamesTheBlockingPackage() {
        CameraGate.Decision d = CameraGate.decide(
                true, true, AppScope.PKG_DOUYIN, ALLOWED);
        assertTrue(d.reason.contains(AppScope.PKG_DOUYIN));
    }

    // ---- grace-state-machine action planning ----

    @Test
    public void screenOffAlwaysUnbinds() {
        assertEquals(CameraGate.Action.UNBIND,
                CameraGate.plan(false, true, true, false, false));
        assertEquals(CameraGate.Action.UNBIND,
                CameraGate.plan(false, false, true, false, true));
    }

    @Test
    public void allowedForegroundBindsWhenCameraIsOff() {
        assertEquals(CameraGate.Action.BIND,
                CameraGate.plan(true, true, false, false, false));
    }

    @Test
    public void allowedForegroundStaysWhenAlreadyBound() {
        assertEquals(CameraGate.Action.NONE,
                CameraGate.plan(true, true, true, false, false));
    }

    @Test
    public void comingBackDuringGraceCancelsThePendingUnbind() {
        assertEquals(CameraGate.Action.CANCEL_PENDING_UNBIND,
                CameraGate.plan(true, true, true, true, false));
    }

    @Test
    public void leavingAnAllowedAppSchedulesGraceUnbind() {
        assertEquals(CameraGate.Action.SCHEDULE_UNBIND,
                CameraGate.plan(true, false, true, false, false));
    }

    @Test
    public void repeatedNonAllowedTicksDoNotReschedule() {
        assertEquals(CameraGate.Action.NONE,
                CameraGate.plan(true, false, true, true, false));
    }

    @Test
    public void nonAllowedWithNoCameraBindsNothing() {
        assertEquals(CameraGate.Action.UNBIND,
                CameraGate.plan(true, false, false, false, false));
    }

    @Test
    public void immediateSignalUnbindsEvenDuringGrace() {
        assertEquals(CameraGate.Action.UNBIND,
                CameraGate.plan(true, false, true, true, true));
    }

    // ---- grace-expiry reconciliation ----

    @Test
    public void vetoesUnbindWhenRealForegroundIsAllowed() {
        assertTrue(CameraGate.shouldVetoUnbind(AppScope.PKG_HONGGUO, ALLOWED));
    }

    @Test
    public void confirmsUnbindForANonAllowedPackage() {
        assertFalse(CameraGate.shouldVetoUnbind(AppScope.PKG_DOUYIN, ALLOWED));
    }

    @Test
    public void nullForegroundConfirmsUnbind() {
        assertFalse(CameraGate.shouldVetoUnbind(null, ALLOWED));
    }

    @Test
    public void nullAllowListNeverVetoes() {
        assertFalse(CameraGate.shouldVetoUnbind(AppScope.PKG_HONGGUO, null));
        assertFalse(CameraGate.shouldVetoUnbind(AppScope.PKG_HONGGUO, Collections.emptySet()));
    }
}
