package local.airgesture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Pure-JVM checks for the hand-pose port of pc/hand_pose.py. Synthetic hands come
 * from TestHands (same builder as pc/test_classifier.py), so the 1.05 ratio /
 * 140-degree thresholds are exercised without a camera.
 */
public class HandPoseClassifierTest {

    @Test
    public void fingerCountMapsToDirection() {
        Direction[] expected = {Direction.UP, Direction.DOWN, Direction.LEFT, Direction.RIGHT};
        for (int count = 1; count <= 4; count++) {
            HandPose pose = HandPoseClassifier.classify(
                    TestHands.makePoseHand(0.5, 0.6, count));
            assertEquals(count, pose.fingerCount);
            assertEquals(expected[count - 1], pose.direction);
            assertTrue(pose.isPointing());
        }
    }

    @Test
    public void bentFingerWithLongWristDistanceStaysCurled() {
        // Back-facing misread: a bent tip can still sit far from the wrist, so the
        // wrist ratio alone would call it extended; the joint-angle gate rejects it.
        double[][] hand = TestHands.makePoseHand(0.5, 0.6, 0);
        hand[8] = new double[]{0.62, 0.55, 0.0};
        boolean[] extended = HandPoseClassifier.countExtendedFingers(hand);
        assertFalse("index finger bent but read as extended", extended[0]);
    }

    @Test
    public void fistAndOtherShapesHaveNoDirection() {
        HandPose pose = HandPoseClassifier.classify(TestHands.makePoseHand(0.5, 0.6, 0));
        assertEquals(0, pose.fingerCount);
        assertNull(pose.direction);
        assertFalse(pose.isPointing());
    }

    @Test
    public void straightFingerOpensBothGates() {
        // One extended finger: long wrist ratio AND near-180 PIP angle.
        double[][] hand = TestHands.makePoseHand(0.5, 0.6, 1);
        boolean[] extended = HandPoseClassifier.countExtendedFingers(hand);
        assertTrue(extended[0]);
        assertTrue(HandGeometry.jointAngle(hand, 5, 6, 8) > 170.0);
    }
}
