package local.airgesture;

/**
 * Pure geometry mapping an encoded direction to a swipe stroke inside a window.
 * Generalised from hongguo's single swipeUp: the vertical fractions are kept
 * identical for UP/DOWN, and LEFT/RIGHT use the same margin horizontally. Returns
 * plain floats (not android.graphics.Path) so the mapping stays JVM-unit-testable;
 * the accessibility service turns a Stroke into an Android Path.
 */
public final class SwipeGesture {
    /**
     * Stroke travel time. A 250 ms A/B build technically worked (30/30 completed,
     * hongguo registered the faster stroke) but felt less responsive in hand and
     * gave weaker horizontal-swipe feedback, so it was reverted to hongguo's proven
     * 400 ms value after the 2026-12-08 on-device comparison.
     */
    public static final long DURATION_MS = 400;

    private static final float VERTICAL_START = 0.65f;
    private static final float VERTICAL_END = 0.30f;
    // Horizontal travel is 0.7 of the screen width, deliberately past the ~0.5
    // exit threshold. On-device human-finger testing (2026-12-08) showed the player
    // page's horizontal transition only completes on a fast fling OR a slow drag
    // whose travel exceeds half the screen; the old 0.75->0.25 (exactly 0.5) drag
    // sat on the threshold and sprang back. Vertical swipes keep their shorter
    // travel because the vertical pager turns over at a much lower threshold.
    private static final float HORIZONTAL_START = 0.85f;
    private static final float HORIZONTAL_END = 0.15f;

    /** Start/end points in screen pixels for one stroke. */
    public static final class Stroke {
        public final float startX;
        public final float startY;
        public final float endX;
        public final float endY;

        Stroke(float startX, float startY, float endX, float endY) {
            this.startX = startX;
            this.startY = startY;
            this.endX = endX;
            this.endY = endY;
        }
    }

    private SwipeGesture() {
    }

    public static Stroke strokeFor(int windowWidth, int windowHeight, Direction direction) {
        float centerX = windowWidth / 2.0f;
        float centerY = windowHeight / 2.0f;
        switch (direction) {
            case UP:
                // Finger drags upward: end point is higher than the start (next video).
                return new Stroke(centerX, windowHeight * VERTICAL_START,
                        centerX, windowHeight * VERTICAL_END);
            case DOWN:
                return new Stroke(centerX, windowHeight * VERTICAL_END,
                        centerX, windowHeight * VERTICAL_START);
            case LEFT:
                // Finger drags left: end point is farther left than the start.
                return new Stroke(windowWidth * HORIZONTAL_START, centerY,
                        windowWidth * HORIZONTAL_END, centerY);
            case RIGHT:
                return new Stroke(windowWidth * HORIZONTAL_END, centerY,
                        windowWidth * HORIZONTAL_START, centerY);
            default:
                throw new IllegalArgumentException("unknown direction: " + direction);
        }
    }
}
