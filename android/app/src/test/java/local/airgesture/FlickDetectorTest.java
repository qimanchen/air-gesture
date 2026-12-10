package local.airgesture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * JVM port of pc/test_classifier.py flick cases. The core contract: the encoded
 * finger count decides direction while the physical flick only triggers.
 */
public class FlickDetectorTest {

    private static final long FRAME_MS = TestHands.FRAME_MS;

    @Test
    public void eachEncodedPoseFiresItsOwnDirection() {
        Direction[] expected = {Direction.UP, Direction.DOWN, Direction.LEFT, Direction.RIGHT};
        for (int count = 1; count <= 4; count++) {
            FlickDetector detector = new FlickDetector();
            double[][] hand = TestHands.makePoseHand(0.5, 0.6, count);
            List<GestureEvent> events = TestHands.flick(detector, hand);
            assertEquals("count=" + count, 1, events.size());
            assertEquals(expected[count - 1], events.get(0).direction);
            assertEquals(count, events.get(0).fingerCount);
        }
    }

    @Test
    public void physicalMotionDirectionIsIgnored() {
        // One finger means UP regardless of whether the hand moves right or left.
        for (double sign : new double[]{-1.0, 1.0}) {
            FlickDetector detector = new FlickDetector();
            double[][] hand = TestHands.makePoseHand(0.5, 0.6, 1);
            double unit = HandGeometry.palmScale(hand);
            for (int k = 0; k < 2; k++) {
                detector.update(hand, k * FRAME_MS);
            }
            List<GestureEvent> events = new ArrayList<>();
            for (int k = 0; k < 4; k++) {
                events.addAll(detector.update(
                        TestHands.shifted(hand, sign * 0.4 * unit * (k + 1), 0.0),
                        (2 + k) * FRAME_MS));
            }
            assertEquals(1, events.size());
            assertEquals(Direction.UP, events.get(0).direction);
        }
    }

    @Test
    public void slowMotionDoesNotFire() {
        FlickDetector detector = new FlickDetector();
        double[][] hand = TestHands.makePoseHand(0.5, 0.6, 1);
        double unit = HandGeometry.palmScale(hand);
        List<GestureEvent> events = new ArrayList<>();
        // Same travel spread over long windows keeps the speed under the gate.
        for (int k = 0; k < 12; k++) {
            events.addAll(detector.update(
                    TestHands.shifted(hand, 0.05 * unit * k, 0.0), k * 100L));
        }
        assertTrue(events.isEmpty());
    }

    @Test
    public void fistMotionDoesNotFire() {
        FlickDetector detector = new FlickDetector();
        double[][] hand = TestHands.makePoseHand(0.5, 0.6, 0);
        assertTrue(TestHands.flick(detector, hand).isEmpty());
    }

    @Test
    public void fistAfterAPoseStaysSilent() {
        // A fist moved right after a pointing pose must not reuse stale pose votes.
        FlickDetector detector = new FlickDetector();
        double[][] pointing = TestHands.makePoseHand(0.5, 0.6, 1);
        double[][] fist = TestHands.makePoseHand(0.5, 0.6, 0);
        double unit = HandGeometry.palmScale(fist);
        for (int k = 0; k < 3; k++) {
            detector.update(pointing, k * FRAME_MS);
        }
        List<GestureEvent> events = new ArrayList<>();
        for (int k = 0; k < 5; k++) {
            events.addAll(detector.update(
                    TestHands.shifted(fist, 0.4 * unit * (k + 1), 0.0),
                    (3 + k) * FRAME_MS));
        }
        assertTrue(events.isEmpty());
    }

    @Test
    public void currentFramePoseDecidesDirection() {
        // Older 3-finger frames stay in the window, but a current 4-finger flick
        // fires RIGHT (the pose visible now), not the window's plurality.
        FlickDetector detector = new FlickDetector();
        double[][] hand3 = TestHands.makePoseHand(0.5, 0.6, 3);
        double[][] hand4 = TestHands.makePoseHand(0.5, 0.6, 4);
        double unit = HandGeometry.palmScale(hand3);
        for (int k = 0; k < 4; k++) {
            detector.update(hand3, k * FRAME_MS);
        }
        List<GestureEvent> events = new ArrayList<>();
        for (int k = 0; k < 4; k++) {
            events.addAll(detector.update(
                    TestHands.shifted(hand4, 0.4 * unit * (k + 1), 0.0),
                    (4 + k) * FRAME_MS));
        }
        assertFalse(events.isEmpty());
        for (GestureEvent e : events) {
            assertEquals(Direction.RIGHT, e.direction);
        }
    }

    @Test
    public void singleJitteryFrameWithoutStableWindowDoesNotFire() {
        // Only two pointing frames exist (< minPoseFrames=3), so nothing fires.
        FlickDetector detector = new FlickDetector();
        double[][] hand1 = TestHands.makePoseHand(0.5, 0.6, 1);
        double unit = HandGeometry.palmScale(hand1);
        detector.update(hand1, 0);
        List<GestureEvent> events = detector.update(
                TestHands.shifted(hand1, 0.8 * unit, 0.0), FRAME_MS);
        assertTrue(events.isEmpty());
    }

    @Test
    public void poseSwitchThenStableNewPoseFires() {
        FlickDetector detector = new FlickDetector();
        double[][] hand3 = TestHands.makePoseHand(0.5, 0.6, 3);
        double unit = HandGeometry.palmScale(hand3);
        for (int k = 0; k < 6; k++) {
            detector.update(hand3, k * FRAME_MS);
        }
        List<GestureEvent> events = new ArrayList<>();
        for (int k = 0; k < 4; k++) {
            events.addAll(detector.update(
                    TestHands.shifted(hand3, 0.4 * unit * (k + 1), 0.0),
                    (6 + k) * FRAME_MS));
        }
        assertEquals(1, events.size());
        assertEquals(Direction.LEFT, events.get(0).direction);
    }

    @Test
    public void singleFrameMotionJitterDoesNotChangeDirection() {
        // A stable 2-finger flick with one middle frame briefly misread as 1
        // finger still fires DOWN, never UP.
        FlickDetector detector = new FlickDetector();
        double[][] hand2 = TestHands.makePoseHand(0.5, 0.6, 2);
        double[][] hand1 = TestHands.makePoseHand(0.5, 0.6, 1);
        double unit = HandGeometry.palmScale(hand2);
        for (int k = 0; k < 3; k++) {
            detector.update(hand2, k * FRAME_MS);
        }
        List<GestureEvent> events = new ArrayList<>();
        for (int k = 0; k < 5; k++) {
            double[][] hand = (k == 2) ? hand1 : hand2; // one jitter frame
            events.addAll(detector.update(
                    TestHands.shifted(hand, 0.4 * unit * (k + 1), 0.0),
                    (3 + k) * FRAME_MS));
        }
        assertFalse(events.isEmpty());
        for (GestureEvent e : events) {
            assertEquals(Direction.DOWN, e.direction);
        }
    }

    @Test
    public void oneFlickOneEventUntilRestRearms() {
        FlickDetector detector = new FlickDetector();
        double[][] hand = TestHands.makePoseHand(0.5, 0.6, 1);
        assertEquals(1, TestHands.flick(detector, hand).size());
        // Keep moving without resting: no second event even past the cooldown.
        double unit = HandGeometry.palmScale(hand);
        long t = 6 * FRAME_MS;
        List<GestureEvent> events = new ArrayList<>();
        for (int k = 1; k < 10; k++) {
            events.addAll(detector.update(
                    TestHands.shifted(hand, 0.4 * unit * k, 0.0), t + k * FRAME_MS));
        }
        assertTrue(events.isEmpty());
        assertFalse(detector.isArmed());
    }

    @Test
    public void restRearmsAndASecondFlickFires() {
        FlickDetector detector = new FlickDetector();
        FlickConfig config = new FlickConfig();
        double[][] hand = TestHands.makePoseHand(0.5, 0.6, 2);
        assertEquals(1, TestHands.flick(detector, hand).size());
        // Rest long enough to both re-arm (stillMs) and clear the cooldown.
        long restMs = Math.max(config.stillMs, config.cooldownMs) + 150;
        long t = TestHands.rest(detector, hand, restMs, 6 * FRAME_MS);
        assertTrue(detector.isArmed());
        List<GestureEvent> second = TestHands.flick(detector, hand, 4, 0.4, t);
        assertEquals(1, second.size());
        assertEquals(Direction.DOWN, second.get(0).direction);
    }

    @Test
    public void handLossClearsTheWindow() {
        FlickDetector detector = new FlickDetector();
        double[][] hand = TestHands.makePoseHand(0.5, 0.6, 1);
        detector.update(hand, 0);
        detector.update(TestHands.shifted(hand, 0.02, 0.0), FRAME_MS);
        // A long gap with no hand drops all samples.
        detector.update(null, FRAME_MS + new FlickConfig().gapMs + 50);
        assertEquals(0, detector.sampleWindowSize());
    }

    @Test
    public void singleJumpyFrameDoesNotFire() {
        FlickDetector detector = new FlickDetector();
        double[][] hand = TestHands.makePoseHand(0.5, 0.6, 1);
        double unit = HandGeometry.palmScale(hand);
        detector.update(hand, 0);
        // One large jump on the next frame cannot build a valid flick.
        List<GestureEvent> events = detector.update(
                TestHands.shifted(hand, 2.0 * unit, 0.0), FRAME_MS);
        assertTrue(events.isEmpty());
    }
}
