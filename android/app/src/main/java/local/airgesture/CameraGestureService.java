package local.airgesture;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;
import android.view.Display;

import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;

import com.google.common.util.concurrent.ListenableFuture;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Sensing half of the stage-4 architecture. A camera-typed foreground service that
 * owns CameraX + the HandLandmarker + the FlickDetector, and forwards each fired
 * GestureEvent to the accessibility service for injection. The service itself is a
 * LifecycleOwner so CameraX can bind to it; there is no Preview use case because a
 * foreground service has no UI surface. The control Activity reads the volatile
 * state fields to render status.
 *
 * Power gate (event-driven): the FGS stays alive for fast resume, but the camera use
 * case is only bound while the screen is interactive and an allow-listed app is in
 * the foreground. The accessibility service pushes window-state package names here,
 * so no polling is needed — getRootInActiveWindow blocks for the platform 5s timeout
 * on null-root windows (launcher), which froze the main thread under polling. Leaving
 * an allowed app starts a configurable grace countdown ({@link GateConfig}); coming
 * back within it cancels the unbind and the camera never stops. Screen state comes
 * from a DisplayManager listener (SCREEN_ON/OFF broadcasts registered with
 * RECEIVER_NOT_EXPORTED were not delivered on ColorOS) and screen off bypasses the
 * grace to power down immediately. The landmarker model stays loaded across gate
 * cycles, so resume pays only the CameraX rebind cost, not model load.
 */
public class CameraGestureService extends Service implements LifecycleOwner {
    private static final String TAG = "AirGestureSvc";
    private static final String CHANNEL_ID = "air_gesture_camera";
    private static final int NOTIF_ID = 100;
    // Recheck rhythm after a veto. A zero grace ("immediate") must not turn the
    // deferral into a busy loop of postDelayed(0), so vetoes always wait this long.
    private static final long RECONCILE_INTERVAL_MS = 15_000L;

    // Observable state for the control Activity.
    public static volatile boolean running;
    public static volatile String statusText = "stopped";
    public static volatile String lastEvent = "-";
    public static volatile int fps;

    private static volatile CameraGestureService instance;

    public static CameraGestureService getInstance() {
        return instance;
    }

    private final LifecycleRegistry registry = new LifecycleRegistry(this);
    private final ExecutorService analysisExecutor = Executors.newSingleThreadExecutor();
    // The single startup foreground probe may hit the 5s accessibility timeout on a
    // null-root window; keep it off the main thread. No periodic work runs here.
    private final ExecutorService probeExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final FrameConverter frameConverter = new FrameConverter();

    private ProcessCameraProvider cameraProvider;
    private volatile HandLandmarkerRunner runner;
    private FlickDetector detector;
    private AppScope appScope;
    private GateConfig gateConfig;

    // All gate state is touched on the main thread only (window events are posted
    // here, screen receiver callbacks already run here).
    private ImageAnalysis analysis;
    private boolean cameraBound;
    private boolean screenOn;
    private CameraGate.State gateState;
    private String latestForegroundPackage;
    private boolean unbindPending;
    private DisplayManager displayManager;
    private DisplayManager.DisplayListener displayListener;

    private final Runnable pauseTask = new Runnable() {
        @Override
        public void run() {
            // Reconcile before the irreversible unbind: a launcher/systemui window
            // event can arrive ~0.5s after the allowed-app event during a task
            // transition and leave a stale package as the latest event, which would
            // otherwise kill the camera while the user is still watching a video.
            // The root lookup runs off the main thread (5s timeout on null-root
            // windows); the decision is posted back and guarded by unbindPending.
            probeExecutor.execute(() -> {
                AirGestureAccessibilityService accessibility =
                        AirGestureAccessibilityService.getInstance();
                String realPackage = accessibility == null
                        ? null : accessibility.currentForegroundPackage();
                mainHandler.post(() -> reconcileAfterGrace(realPackage));
            });
        }
    };

    private long fpsWindowStartNs = System.nanoTime();
    private int fpsFrames;

    @Override
    public Lifecycle getLifecycle() {
        return registry;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        Log.i(TAG, "service onCreate");
        super.onCreate();
        instance = this;
        registry.setCurrentState(Lifecycle.State.CREATED);
        createChannel();
        appScope = new AppScope(this);
        gateConfig = new GateConfig(this);
        PowerManager powerManager = (PowerManager) getSystemService(POWER_SERVICE);
        screenOn = powerManager.isInteractive();
        registerDisplayListener(powerManager);
    }

    /**
     * Screen state via DisplayManager rather than SCREEN_ON/OFF broadcasts: on
     * ColorOS those broadcasts did not reach a RECEIVER_NOT_EXPORTED dynamic
     * receiver. onDisplayChanged also fires for brightness/refresh-rate changes, so
     * isInteractive() comparison makes the gate react only to real on/off flips.
     */
    private void registerDisplayListener(PowerManager powerManager) {
        displayManager = (DisplayManager) getSystemService(DISPLAY_SERVICE);
        displayListener = new DisplayManager.DisplayListener() {
            @Override
            public void onDisplayAdded(int displayId) {
            }

            @Override
            public void onDisplayRemoved(int displayId) {
            }

            @Override
            public void onDisplayChanged(int displayId) {
                if (displayId != Display.DEFAULT_DISPLAY) {
                    return;
                }
                boolean interactive = powerManager.isInteractive();
                if (interactive == screenOn) {
                    return;
                }
                screenOn = interactive;
                Log.i(TAG, "screen interactive -> " + interactive);
                // Strong signal: power down on off, rebind on on, bypassing grace.
                evaluate(latestForegroundPackage, true);
            }
        };
        displayManager.registerDisplayListener(displayListener, mainHandler);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Log.i(TAG, "onStartCommand enter");
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "camera permission missing, stopping");
            stopSelf();
            return START_NOT_STICKY;
        }
        startForegroundCamera();
        Log.i(TAG, "startForeground returned");
        running = true;
        lastEvent = "-";
        statusText = "starting camera...";
        registry.setCurrentState(Lifecycle.State.RESUMED);
        detector = new FlickDetector();
        startCamera();
        probeForegroundOnce();
        return START_NOT_STICKY;
    }

    /**
     * Window events are not replayed to a freshly enabled accessibility service, so
     * when the FGS starts while an allowed app is already foregrounded there would be
     * no event to bind the camera. One background root-node lookup seeds the current
     * package; friendly content windows return in milliseconds, and a null-root
     * launcher timeout stays off the main thread.
     */
    private void probeForegroundOnce() {
        probeExecutor.execute(() -> {
            AirGestureAccessibilityService accessibility =
                    AirGestureAccessibilityService.getInstance();
            String pkg = accessibility == null
                    ? null : accessibility.currentForegroundPackage();
            mainHandler.post(() -> {
                if (!running) {
                    return;
                }
                latestForegroundPackage = pkg;
                Log.i(TAG, "startup foreground probe -> " + pkg);
                evaluate(pkg, false);
            });
        });
    }

    /** Called by the accessibility service on every window-state change. */
    public void onForegroundPackageChanged(String packageName) {
        mainHandler.post(() -> {
            latestForegroundPackage = packageName;
            evaluate(packageName, false);
        });
    }

    private void startForegroundCamera() {
        Notification notification = buildNotification(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA);
        } else {
            startForeground(NOTIF_ID, notification);
        }
    }

    private void createChannel() {
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, getString(R.string.notification_channel),
                NotificationManager.IMPORTANCE_LOW);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }

    private Notification buildNotification(boolean paused) {
        int textRes = paused ? R.string.notification_text_paused : R.string.notification_text;
        return new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.notification_title))
                .setContentText(getString(textRes))
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setOngoing(true)
                .build();
    }

    private void refreshNotification(boolean paused) {
        getSystemService(NotificationManager.class)
                .notify(NOTIF_ID, buildNotification(paused));
    }

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            try {
                cameraProvider = future.get();
                Log.i(TAG, "camera provider ready");
                analysis = new ImageAnalysis.Builder()
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build();
                analysis.setAnalyzer(analysisExecutor, this::analyze);
                // The gate decides the first bind; starting while screen-off or a
                // non-allowed app foregrounded must not power up the camera at all.
                evaluate(latestForegroundPackage, false);
            } catch (Exception e) {
                Log.e(TAG, "camera provider init failed", e);
                statusText = "camera bind failed: " + e.getMessage();
            }
        }, mainHandler::post);
    }

    private void bindCamera() {
        if (cameraProvider == null || analysis == null || cameraBound) {
            return;
        }
        cameraProvider.unbindAll();
        cameraProvider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis);
        cameraBound = true;
    }

    private void unbindCamera() {
        if (cameraProvider == null || !cameraBound) {
            return;
        }
        cameraProvider.unbindAll();
        cameraBound = false;
    }

    /**
     * Re-evaluate the power gate from the latest foreground package. Main-thread only.
     *
     * @param immediate screen events pass true to bypass grace lagging
     */
    private void evaluate(String foregroundPackage, boolean immediate) {
        AirGestureAccessibilityService accessibility =
                AirGestureAccessibilityService.getInstance();
        CameraGate.Decision decision = CameraGate.decide(screenOn,
                accessibility != null, foregroundPackage, appScope.getPackages());
        CameraGate.Action action = CameraGate.plan(screenOn, decision.shouldRun(),
                cameraBound, unbindPending, immediate);
        Log.i(TAG, "gate evaluate pkg=" + foregroundPackage + " action=" + action
                + " state=" + decision.state + " (" + decision.reason + ")");

        switch (action) {
            case BIND:
                cancelPause();
                transitionTo(decision, true);
                bindCamera();
                statusText = "camera ready";
                break;
            case UNBIND:
                cancelPause();
                transitionTo(decision, false);
                unbindCamera();
                statusText = "paused: " + decision.reason;
                break;
            case SCHEDULE_UNBIND:
                schedulePause(decision);
                break;
            case CANCEL_PENDING_UNBIND:
                cancelPause();
                transitionTo(decision, true);
                statusText = "camera ready";
                break;
            case NONE:
                if (!decision.shouldRun()) {
                    statusText = "paused: " + decision.reason;
                }
                break;
            default:
                break;
        }
    }

    private void transitionTo(CameraGate.Decision decision, boolean runningState) {
        if (decision.state == gateState) {
            return;
        }
        Log.i(TAG, "camera gate " + gateState + " -> " + decision.state
                + " (" + decision.reason + ")");
        gateState = decision.state;
        refreshNotification(!runningState);
    }

    private void schedulePause(CameraGate.Decision decision) {
        long graceMs = gateConfig.graceMs();
        unbindPending = true;
        mainHandler.removeCallbacks(pauseTask);
        mainHandler.postDelayed(pauseTask, graceMs);
        Log.i(TAG, "leave allowed app, unbind scheduled in " + graceMs
                + "ms (" + decision.reason + ")");
        statusText = "pausing in " + (graceMs / 1000) + "s: " + decision.reason;
    }

    private void cancelPause() {
        if (!unbindPending) {
            return;
        }
        unbindPending = false;
        mainHandler.removeCallbacks(pauseTask);
        Log.i(TAG, "pending unbind cancelled, camera stays on");
    }

    /**
     * Grace-expiry decision on the main thread after the background root lookup.
     * An allowed real foreground vetoes the unbind and defers it by another grace
     * period (stale system-UI event case); anything else, including a null root,
     * confirms the pause. The unbindPending guard drops results of lookups whose
     * countdown was already cancelled by a window event or screen-off.
     */
    private void reconcileAfterGrace(String realForegroundPackage) {
        if (!running || !unbindPending) {
            return;
        }
        if (CameraGate.shouldVetoUnbind(realForegroundPackage, appScope.getPackages())) {
            Log.i(TAG, "grace unbind vetoed, real foreground=" + realForegroundPackage
                    + ", recheck in " + RECONCILE_INTERVAL_MS + "ms");
            mainHandler.removeCallbacks(pauseTask);
            mainHandler.postDelayed(pauseTask, RECONCILE_INTERVAL_MS);
            if (gateState != CameraGate.State.ACTIVE) {
                Log.i(TAG, "camera gate " + gateState + " -> ACTIVE (veto)");
                gateState = CameraGate.State.ACTIVE;
                refreshNotification(false);
            }
            statusText = "camera ready";
            return;
        }
        unbindPending = false;
        String decisionPackage = realForegroundPackage != null
                ? realForegroundPackage : latestForegroundPackage;
        Log.i(TAG, "grace confirmed, unbinding (real foreground=" + realForegroundPackage + ")");
        evaluate(decisionPackage, true);
    }

    private void analyze(ImageProxy image) {
        try {
            Bitmap bitmap = frameConverter.toBitmap(image);
            long timestampMs = image.getImageInfo().getTimestamp() / 1_000_000L;
            if (runner == null) {
                runner = new HandLandmarkerRunner(this);
            }
            long t0 = System.nanoTime();
            double[][] points = runner.detect(bitmap, timestampMs);
            long inferMs = (System.nanoTime() - t0) / 1_000_000L;
            List<GestureEvent> events = detector.update(points, timestampMs);
            int currentFps = tickFps();
            updateStatus(points, currentFps, inferMs);
            for (GestureEvent event : events) {
                // Detection-side latency probe: span is the sample-window time from
                // its first frame to this firing frame, i.e. how long the detector
                // took to recognise the flick. Low frequency (one line per event).
                FlickDetector.Metrics m = detector.lastMetrics();
                Log.i(TAG, "gesture fired: " + event.direction
                        + " fingers=" + event.fingerCount
                        + " span=" + m.span + "ms"
                        + " travel=" + String.format(Locale.US, "%.2f", event.distance) + "palms"
                        + " speed=" + String.format(Locale.US, "%.1f", m.speed)
                        + " fps=" + currentFps);
                dispatchOnMain(event);
            }
        } catch (Exception e) {
            Log.e(TAG, "analyze failed", e);
        } finally {
            image.close();
        }
    }

    private void dispatchOnMain(GestureEvent event) {
        mainHandler.post(() -> {
            lastEvent = event.direction + " (fingers=" + event.fingerCount + ")";
            AirGestureAccessibilityService accessibility =
                    AirGestureAccessibilityService.getInstance();
            if (accessibility != null) {
                accessibility.onGestureEvent(event.direction);
            } else {
                Log.w(TAG, "gesture " + event.direction
                        + " fired but accessibility service not connected");
            }
        });
    }

    private void updateStatus(double[][] points, int currentFps, long inferMs) {
        String line;
        if (points == null) {
            line = "NO HAND";
        } else {
            HandPose pose = HandPoseClassifier.classify(points);
            if (pose.isPointing()) {
                line = pose.fingerCount + " fingers -> " + pose.direction;
            } else {
                line = "fist/other ext=" + bits(pose.extended);
            }
        }
        fps = currentFps;
        statusText = line + " | FPS " + currentFps + " | infer " + inferMs + "ms";
    }

    private static String bits(boolean[] extended) {
        StringBuilder sb = new StringBuilder();
        for (boolean e : extended) {
            sb.append(e ? '1' : '0');
        }
        return sb.toString();
    }

    private int tickFps() {
        fpsFrames++;
        long now = System.nanoTime();
        long elapsed = now - fpsWindowStartNs;
        if (elapsed >= 1_000_000_000L) {
            fps = (int) Math.round(fpsFrames * 1_000_000_000.0 / elapsed);
            fpsWindowStartNs = now;
            fpsFrames = 0;
        }
        return fps;
    }

    @Override
    public void onDestroy() {
        running = false;
        instance = null;
        statusText = "stopped";
        mainHandler.removeCallbacks(pauseTask);
        if (displayManager != null && displayListener != null) {
            displayManager.unregisterDisplayListener(displayListener);
            displayListener = null;
        }
        registry.setCurrentState(Lifecycle.State.DESTROYED);
        if (cameraProvider != null) {
            cameraProvider.unbindAll();
        }
        cameraBound = false;
        shutdownExecutor(analysisExecutor);
        shutdownExecutor(probeExecutor);
        if (runner != null) {
            runner.close();
        }
        frameConverter.close();
        super.onDestroy();
    }

    private static void shutdownExecutor(ExecutorService executor) {
        executor.shutdown();
        try {
            executor.awaitTermination(500, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
