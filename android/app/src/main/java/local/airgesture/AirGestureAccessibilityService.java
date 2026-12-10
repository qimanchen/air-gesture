package local.airgesture;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.graphics.Path;
import android.graphics.Rect;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * Injection half of the stage-4 architecture. Window-state events are received for
 * every package (the XML sets no packageNames filter) and their package name is
 * pushed to the camera service so its power gate is purely event-driven — polling
 * getRootInActiveWindow blocks for the platform 5s timeout on null-root windows such
 * as the launcher. Injection stays allow-list only: {@link #onGestureEvent} still
 * runs the runtime {@link AppScope} gate, so a non-allowed app can never receive a
 * swipe. This class never opens the camera; a separate foreground service does the
 * sensing and calls {@link #onGestureEvent(Direction)}.
 */
public class AirGestureAccessibilityService extends AccessibilityService {
    private static final String TAG = "AirGestureA11y";

    private static volatile AirGestureAccessibilityService instance;

    private AppScope appScope;

    /** Latest activity class name; diagnostic logs only, not a gate. */
    private String foregroundActivity;

    public static AirGestureAccessibilityService getInstance() {
        return instance;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        appScope = new AppScope(this);
        Log.i(TAG, "accessibility service connected, allowed=" + appScope.getPackages());
    }

    @Override
    public boolean onUnbind(Intent intent) {
        instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return;
        }
        CharSequence pkg = event.getPackageName();
        String packageName = pkg == null ? null : pkg.toString();
        CharSequence className = event.getClassName();
        // Activity windows report a class name ending in "Activity"; popups report a view class.
        if (className != null && className.toString().endsWith("Activity")) {
            foregroundActivity = className.toString();
        }
        CameraGestureService cameraService = CameraGestureService.getInstance();
        if (cameraService != null) {
            cameraService.onForegroundPackageChanged(packageName);
        }
    }

    @Override
    public void onInterrupt() {
    }

    /**
     * One-shot foreground lookup used to seed the camera gate at service startup,
     * when no window event has been observed yet. Friendly content windows return in
     * milliseconds; null-root windows such as the launcher hit the platform 5s
     * timeout, so callers must run this off the main thread.
     */
    public String currentForegroundPackage() {
        long t0 = android.os.SystemClock.uptimeMillis();
        AccessibilityNodeInfo root = getRootInActiveWindow();
        long lookupMs = android.os.SystemClock.uptimeMillis() - t0;
        if (root == null) {
            Log.i(TAG, "foreground lookup " + lookupMs + "ms -> null root");
            return null;
        }
        try {
            String pkg = root.getPackageName() == null ? null : root.getPackageName().toString();
            Log.i(TAG, "foreground lookup " + lookupMs + "ms -> " + pkg);
            return pkg;
        } finally {
            recycleNode(root);
        }
    }

    /**
     * Entry point for a gesture detected by the camera foreground service. The
     * runtime allow-list gate is the only injection filter: a swipe is dispatched
     * solely when the foreground window's package is in the user allow-list.
     */
    public void onGestureEvent(Direction direction) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            Log.i(TAG, "ignore " + direction + ": no active window");
            return;
        }
        String packageName = root.getPackageName() == null ? null : root.getPackageName().toString();
        try {
            if (!appScope.allows(packageName)) {
                Log.i(TAG, "ignore " + direction + ": out of scope pkg="
                        + packageName + " activity=" + foregroundActivity);
                return;
            }
            Rect window = new Rect();
            root.getBoundsInScreen(window);
            dispatchSwipe(window, direction);
        } finally {
            recycleNode(root);
        }
    }

    @SuppressWarnings("deprecation") // no-op on API 33+ (system-managed) but still required on API 28-32
    private static void recycleNode(AccessibilityNodeInfo node) {
        node.recycle();
    }

    private void dispatchSwipe(Rect window, Direction direction) {
        SwipeGesture.Stroke stroke =
                SwipeGesture.strokeFor(window.width(), window.height(), direction);
        Path path = new Path();
        path.moveTo(stroke.startX, stroke.startY);
        path.lineTo(stroke.endX, stroke.endY);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(
                        path, 0, SwipeGesture.DURATION_MS))
                .build();
        boolean dispatched = dispatchGesture(gesture, new GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription gestureDescription) {
                Log.i(TAG, "swipe " + direction + " completed");
            }

            @Override
            public void onCancelled(GestureDescription gestureDescription) {
                Log.w(TAG, "swipe " + direction + " cancelled");
            }
        }, null);
        Log.i(TAG, "swipe " + direction + " dispatched=" + dispatched
                + " window=" + window.toShortString());
    }
}
