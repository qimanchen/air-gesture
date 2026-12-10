package local.airgesture;

/** A fired swipe: encoded direction, when it fired, travel in palms, finger count. */
public final class GestureEvent {
    public final Direction direction;
    public final long timestampMs;
    public final double distance;   // window travel in palms
    public final int fingerCount;   // encoded pose that produced the direction

    public GestureEvent(Direction direction, long timestampMs, double distance, int fingerCount) {
        this.direction = direction;
        this.timestampMs = timestampMs;
        this.distance = distance;
        this.fingerCount = fingerCount;
    }
}
