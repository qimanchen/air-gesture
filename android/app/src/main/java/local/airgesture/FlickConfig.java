package local.airgesture;

/**
 * Flick-detector thresholds, ported from pc/classifier.py ClassifierConfig.
 * Distances are in palms (wrist-to-palm-centre units); times are in milliseconds.
 * The finger-extension ratio/angle live in HandPoseClassifier, not here, so the
 * pose geometry has a single source of truth.
 */
public final class FlickConfig {
    public final long windowMs;          // sample window for travel/speed
    public final long poseWindowMs;      // recent pointing-pose window
    public final long minSpanMs;         // a flick must span at least this long
    public final double minSpeed;        // palms per second
    public final double minTravelPalms;  // minimum window travel
    public final double stillSpeed;      // below this recent speed the hand rests
    public final long stillMs;           // rest duration required to re-arm
    public final long gapMs;             // hand missing longer than this clears windows
    public final int minPoseFrames;      // min pointing frames in the pose window
    public final int continuityFrames;   // recent pointing frames inspected for continuity
    public final int continuityMinHits;  // current pose must recur this many times
    public final long cooldownMs;        // silence after a fired event

    public FlickConfig() {
        this(200, 400, 60, 4.0, 0.6, 1.5, 150, 300, 3, 3, 2, 600);
    }

    public FlickConfig(long windowMs, long poseWindowMs, long minSpanMs, double minSpeed,
                       double minTravelPalms, double stillSpeed, long stillMs, long gapMs,
                       int minPoseFrames, int continuityFrames, int continuityMinHits,
                       long cooldownMs) {
        this.windowMs = windowMs;
        this.poseWindowMs = poseWindowMs;
        this.minSpanMs = minSpanMs;
        this.minSpeed = minSpeed;
        this.minTravelPalms = minTravelPalms;
        this.stillSpeed = stillSpeed;
        this.stillMs = stillMs;
        this.gapMs = gapMs;
        this.minPoseFrames = minPoseFrames;
        this.continuityFrames = continuityFrames;
        this.continuityMinHits = continuityMinHits;
        this.cooldownMs = cooldownMs;
    }
}
