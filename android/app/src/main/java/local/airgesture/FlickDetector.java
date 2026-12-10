package local.airgesture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Hand-pose-encoded flick detector, ported line-for-line from pc/classifier.py.
 * Direction comes from the current hand pose, never from the physical motion
 * direction; a fast fingertip flick only triggers whatever the pose encodes.
 * Pure logic over isotropic double[21][3] points, fully unit-testable on the JVM.
 */
public final class FlickDetector {

    private static final class Sample {
        final long t;
        final double x;
        final double y;
        final double nx;
        final double ny;

        Sample(long t, double x, double y, double nx, double ny) {
            this.t = t;
            this.x = x;
            this.y = y;
            this.nx = nx;
            this.ny = ny;
        }
    }

    private static final class PoseSample {
        final long t;
        final Direction direction;

        PoseSample(long t, Direction direction) {
            this.t = t;
            this.direction = direction;
        }
    }

    /** Current-window motion metrics, mirroring the Python (ready, travel, speed, span). */
    public static final class Metrics {
        public boolean ready;
        public double travel;
        public double speed;
        public long span;

        Metrics(boolean ready, double travel, double speed, long span) {
            this.ready = ready;
            this.travel = travel;
            this.speed = speed;
            this.span = span;
        }
    }

    private final FlickConfig config;
    private final ArrayList<Sample> samples = new ArrayList<>();
    private final ArrayList<PoseSample> poses = new ArrayList<>();
    private boolean hasSeen;
    private long lastSeen;
    private long cooldownUntil;
    private boolean armed = true;
    private long stillSince = -1;
    private HandPose lastPose;
    private Metrics motionReady = new Metrics(false, 0.0, 0.0, 0);

    public FlickDetector() {
        this(new FlickConfig());
    }

    public FlickDetector(FlickConfig config) {
        this.config = config;
    }

    /**
     * Feed one classified frame.
     *
     * @param isotropicPoints 21 isotropic landmarks, or null when no hand is visible
     * @param timestampMs     frame timestamp in milliseconds
     * @return the gesture event if a flick fired this frame, otherwise an empty list
     */
    public List<GestureEvent> update(double[][] isotropicPoints, long timestampMs) {
        if (isotropicPoints == null) {
            if (hasSeen && timestampMs - lastSeen > config.gapMs) {
                samples.clear();
                poses.clear();
                stillSince = -1;
            }
            hasSeen = true;
            lastSeen = timestampMs;
            return Collections.emptyList();
        }
        if (hasSeen && timestampMs - lastSeen > config.gapMs) {
            samples.clear();
            poses.clear();
            stillSince = -1;
        }
        hasSeen = true;
        lastSeen = timestampMs;

        HandPose pose = HandPoseClassifier.classify(isotropicPoints);
        lastPose = pose;

        double[] centroid = HandGeometry.fingertipCentroid(isotropicPoints);
        double unit = HandGeometry.palmScale(isotropicPoints);
        double nx = centroid[0] / unit;
        double ny = centroid[1] / unit;
        samples.add(new Sample(timestampMs, centroid[0], centroid[1], nx, ny));
        // Only pointing frames enter the pose queue: a fist/open-palm frame must
        // not linger as a stale vote that could fire later.
        if (pose.direction != null) {
            poses.add(new PoseSample(timestampMs, pose.direction));
        }
        while (!samples.isEmpty() && timestampMs - samples.get(0).t > config.windowMs) {
            samples.remove(0);
        }
        while (!poses.isEmpty() && timestampMs - poses.get(0).t > config.poseWindowMs) {
            poses.remove(0);
        }

        updateRest(timestampMs, nx, ny);
        if (!armed && stillSince >= 0 && timestampMs - stillSince >= config.stillMs) {
            armed = true;
        }

        // Current-frame-led direction with a short continuity confirmation.
        if (!hasStablePose() || !poseIsContinuous(pose.direction)) {
            return Collections.emptyList();
        }
        motionReady = motionMetrics(timestampMs);

        // The current frame must itself be a pointing hand: historical votes alone
        // can never fire, so a fist moving right after a pose stays silent.
        if (!motionReady.ready || !armed || !pose.isPointing()
                || timestampMs < cooldownUntil) {
            return Collections.emptyList();
        }

        GestureEvent event = new GestureEvent(
                pose.direction, timestampMs, motionReady.travel, pose.fingerCount);
        cooldownUntil = timestampMs + config.cooldownMs;
        armed = false;
        stillSince = -1;
        // Keep the current sample as the start of the next window; poses are retained.
        Sample current = samples.get(samples.size() - 1);
        samples.clear();
        samples.add(current);
        return Collections.singletonList(event);
    }

    private void updateRest(long timestampMs, double nx, double ny) {
        // Recent speed over at most ~100 ms, matching the reference detector.
        Sample reference = null;
        for (int i = samples.size() - 1; i >= 0; i--) {
            Sample s = samples.get(i);
            if (timestampMs - s.t <= 100) {
                reference = s;
            } else {
                break;
            }
        }
        if (reference == null) {
            return;
        }
        double dt = Math.max(timestampMs - reference.t, 1) / 1000.0;
        double dx = nx - reference.nx;
        double dy = ny - reference.ny;
        double recent = Math.sqrt(dx * dx + dy * dy) / dt;
        if (recent < config.stillSpeed) {
            if (stillSince < 0) {
                stillSince = reference.t;
            }
        } else {
            stillSince = -1;
        }
    }

    private boolean hasStablePose() {
        // Validity filter only: enough pointing frames so one jittery frame cannot
        // trigger. Direction itself is read from the current frame, not voted.
        return poses.size() >= config.minPoseFrames;
    }

    private boolean poseIsContinuous(Direction direction) {
        // The current pose must recur in the most recent pointing frames, so a
        // one-frame motion jitter cannot change the fired direction.
        int from = Math.max(0, poses.size() - config.continuityFrames);
        int hits = 0;
        for (int i = from; i < poses.size(); i++) {
            if (poses.get(i).direction == direction) {
                hits++;
            }
        }
        return hits >= config.continuityMinHits;
    }

    private Metrics motionMetrics(long timestampMs) {
        if (samples.size() < 2) {
            return new Metrics(false, 0.0, 0.0, 0);
        }
        Sample first = samples.get(0);
        long span = timestampMs - first.t;
        if (span < config.minSpanMs) {
            return new Metrics(false, 0.0, 0.0, span);
        }
        Sample last = samples.get(samples.size() - 1);
        double dx = last.nx - first.nx;
        double dy = last.ny - first.ny;
        double travel = Math.sqrt(dx * dx + dy * dy);
        double speed = span > 0 ? travel * 1000.0 / span : 0.0;
        boolean ready = speed >= config.minSpeed && travel >= config.minTravelPalms;
        return new Metrics(ready, travel, speed, span);
    }

    // ---- read-only views for the HUD / diagnostics / tests ----

    /** First sample of the current window in isotropic coords, or null. */
    public double[] anchor() {
        return samples.isEmpty() ? null : new double[]{samples.get(0).x, samples.get(0).y};
    }

    public boolean isSwiping() {
        return motionReady.ready;
    }

    public boolean isArmed() {
        return armed;
    }

    public HandPose currentPose() {
        return lastPose;
    }

    public Metrics lastMetrics() {
        return motionReady;
    }

    public long cooldownRemainingMs(long timestampMs) {
        return Math.max(0, cooldownUntil - timestampMs);
    }

    int sampleWindowSize() {
        return samples.size();
    }

    int poseWindowSize() {
        return poses.size();
    }
}
