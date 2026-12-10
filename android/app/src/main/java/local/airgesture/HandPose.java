package local.airgesture;

/** Result of classifying one hand: extended finger count, per-finger bits, direction. */
public final class HandPose {
    public final int fingerCount;          // extended fingers among index..pinky, 0-4
    public final boolean[] extended;       // per-finger flag, index..pinky
    public final Direction direction;      // one of UP/DOWN/LEFT/RIGHT, or null

    public HandPose(int fingerCount, boolean[] extended, Direction direction) {
        this.fingerCount = fingerCount;
        this.extended = extended;
        this.direction = direction;
    }

    /** A pose that can drive a flick (one of the four encoded counts). */
    public boolean isPointing() {
        return direction != null;
    }
}
