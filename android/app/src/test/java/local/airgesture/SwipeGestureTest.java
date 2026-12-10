package local.airgesture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SwipeGestureTest {
    private static final int W = 1080;
    private static final int H = 2400;
    private static final float DELTA = 1e-4f;

    @Test
    public void upDragsFromLowerToUpperOnTheCenterColumn() {
        SwipeGesture.Stroke s = SwipeGesture.strokeFor(W, H, Direction.UP);
        assertEquals(W / 2f, s.startX, DELTA);
        assertEquals(W / 2f, s.endX, DELTA);
        assertTrue(s.startY > s.endY);
        assertEquals(H * 0.65f, s.startY, DELTA);
        assertEquals(H * 0.30f, s.endY, DELTA);
    }

    @Test
    public void downIsTheVerticalMirrorOfUp() {
        SwipeGesture.Stroke up = SwipeGesture.strokeFor(W, H, Direction.UP);
        SwipeGesture.Stroke down = SwipeGesture.strokeFor(W, H, Direction.DOWN);
        assertEquals(up.startY, down.endY, DELTA);
        assertEquals(up.endY, down.startY, DELTA);
        assertEquals(up.startX, down.startX, DELTA);
    }

    @Test
    public void leftDragsFromRightToLeftOnTheCenterRow() {
        SwipeGesture.Stroke s = SwipeGesture.strokeFor(W, H, Direction.LEFT);
        assertEquals(H / 2f, s.startY, DELTA);
        assertEquals(H / 2f, s.endY, DELTA);
        assertTrue(s.startX > s.endX);
        assertEquals(W * 0.85f, s.startX, DELTA);
        assertEquals(W * 0.15f, s.endX, DELTA);
    }

    @Test
    public void horizontalTravelExceedsTheHalfScreenExitThreshold() {
        // Human-finger test: a slow horizontal drag only exits the player page once
        // its travel passes ~0.5 of the width; lock 0.7 so the stroke clears it.
        SwipeGesture.Stroke left = SwipeGesture.strokeFor(W, H, Direction.LEFT);
        SwipeGesture.Stroke right = SwipeGesture.strokeFor(W, H, Direction.RIGHT);
        assertEquals(W * 0.7f, left.startX - left.endX, DELTA);
        assertEquals(W * 0.7f, right.endX - right.startX, DELTA);
    }

    @Test
    public void rightIsTheHorizontalMirrorOfLeft() {
        SwipeGesture.Stroke left = SwipeGesture.strokeFor(W, H, Direction.LEFT);
        SwipeGesture.Stroke right = SwipeGesture.strokeFor(W, H, Direction.RIGHT);
        assertEquals(left.startX, right.endX, DELTA);
        assertEquals(left.endX, right.startX, DELTA);
        assertEquals(left.startY, right.startY, DELTA);
    }

    @Test
    public void strokeDurationStaysAtTheProvenHongguoValue() {
        // A 250 ms A/B was reverted after on-device testing; lock the 400 ms value
        // so an accidental re-tweak cannot drift without an explicit decision.
        assertEquals(400L, SwipeGesture.DURATION_MS);
    }
}
