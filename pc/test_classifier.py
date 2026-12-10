"""Unit tests for the hand-pose-encoded flick detector.

Run: python -m unittest -v test_classifier
No third-party dependency: hands are landmark tuples built by hand. The core
contract under test is that the encoded finger count decides direction, while
the physical flick only triggers and never decides direction.
"""

import math
import unittest

from classifier import ClassifierConfig, Direction, GestureClassifier
from hand_pose import classify_pose, count_extended_fingers, joint_angle
from landmarks import FINGERS, palm_scale

FRAME_MS = 33
LANDMARK_COUNT = 21
_ANGLES = (1.20, 1.45, 1.70, 1.95)


def make_pose_hand(wrist_x, wrist_y, finger_count):
    """A hand whose first `finger_count` fingers are extended, the rest curled."""
    points = [(0.0, 0.0, 0.0)] * LANDMARK_COUNT
    points[0] = (wrist_x, wrist_y, 0.0)
    for i, angle in enumerate(_ANGLES):
        ux, uy = math.cos(angle), math.sin(angle)
        mcp, pip, tip = FINGERS[i]
        points[mcp] = (wrist_x + 0.03 * ux, wrist_y + 0.03 * uy, 0.0)
        points[pip] = (wrist_x + 0.06 * ux, wrist_y + 0.06 * uy, 0.0)
        tip_radius = 0.10 if i < finger_count else 0.04
        points[tip] = (wrist_x + tip_radius * ux, wrist_y + tip_radius * uy, 0.0)
    return points


def shifted(hand, dx, dy):
    return [(p[0] + dx, p[1] + dy, p[2]) for p in hand]


def flick(classifier, hand, frames=4, step_palms=0.4, start_ms=0):
    """Move the whole hand quickly; step is in palm units."""
    unit = palm_scale(hand)
    step = step_palms * unit
    events = []
    # A couple of still frames establish the baseline and pose window.
    for k in range(2):
        events.extend(classifier.update(hand, start_ms + k * FRAME_MS))
    for k in range(frames):
        events.extend(classifier.update(
            shifted(hand, step * (k + 1), 0.0),
            start_ms + (2 + k) * FRAME_MS))
    return events


def rest(classifier, hand, ms, start_ms):
    """Hold the hand still so the detector can re-arm."""
    events = []
    frames = max(1, ms // FRAME_MS)
    for k in range(frames):
        events.extend(classifier.update(hand, start_ms + k * FRAME_MS))
    return events, start_ms + frames * FRAME_MS


class HandPoseTest(unittest.TestCase):
    def test_finger_count_maps_to_direction(self):
        expected = {1: "UP", 2: "DOWN", 3: "LEFT", 4: "RIGHT"}
        for count, direction in expected.items():
            pose = classify_pose(make_pose_hand(0.5, 0.6, count))
            self.assertEqual(pose.finger_count, count)
            self.assertEqual(pose.direction, direction)
            self.assertTrue(pose.is_pointing)

    def test_joint_angle_distinguishes_straight_from_bent(self):
        # Collinear MCP-PIP-TIP -> 180 deg; a bent tip -> a small angle.
        straight = make_pose_hand(0.5, 0.6, 1)
        self.assertGreater(joint_angle(straight, 5, 6, 8), 170.0)
        bent = [p for p in straight]
        bent[8] = (straight[6][0] + 0.01, straight[6][1] - 0.02, 0.0)
        self.assertLess(joint_angle(bent, 5, 6, 8), 90.0)

    def test_bent_finger_with_long_wrist_distance_stays_curled(self):
        # Reproduces the back-facing misread: a bent tip can still sit far from
        # the wrist, so the wrist ratio alone would call it extended. The joint
        # angle gate must reject it.
        hand = make_pose_hand(0.5, 0.6, 0)
        hand[8] = (0.62, 0.55, 0.0)  # far from wrist but bent at the PIP
        extended = count_extended_fingers(hand)
        self.assertFalse(extended[0], "index finger bent but read as extended")

    def test_fist_and_other_shapes_have_no_direction(self):
        pose = classify_pose(make_pose_hand(0.5, 0.6, 0))
        self.assertEqual(pose.finger_count, 0)
        self.assertIsNone(pose.direction)
        self.assertFalse(pose.is_pointing)


class FlickTriggerTest(unittest.TestCase):
    def test_each_encoded_pose_fires_its_own_direction(self):
        expected = {1: Direction.UP, 2: Direction.DOWN,
                    3: Direction.LEFT, 4: Direction.RIGHT}
        for count, direction in expected.items():
            cls = GestureClassifier()
            hand = make_pose_hand(0.5, 0.6, count)
            events = flick(cls, hand)
            self.assertEqual(len(events), 1, count)
            self.assertEqual(events[0].direction, direction)
            self.assertEqual(events[0].finger_count, count)

    def test_physical_motion_direction_is_ignored(self):
        # One finger means UP regardless of whether the hand physically moves
        # right, left, or down: the pose, not the motion, carries direction.
        for sign in (-1.0, 1.0):
            cls = GestureClassifier()
            hand = make_pose_hand(0.5, 0.6, 1)
            unit = palm_scale(hand)
            events = []
            for k in range(2):
                cls.update(hand, k * FRAME_MS)
            for k in range(4):
                events.extend(cls.update(
                    shifted(hand, sign * 0.4 * unit * (k + 1), 0.0),
                    (2 + k) * FRAME_MS))
            self.assertEqual([e.direction for e in events], [Direction.UP])

    def test_slow_motion_does_not_fire(self):
        cls = GestureClassifier()
        hand = make_pose_hand(0.5, 0.6, 1)
        unit = palm_scale(hand)
        events = []
        # Same total travel spread over a long time keeps speed under the gate.
        for k in range(12):
            events.extend(cls.update(
                shifted(hand, 0.05 * unit * k, 0.0), k * 100))
        self.assertEqual(events, [])

    def test_fist_motion_does_not_fire(self):
        cls = GestureClassifier()
        hand = make_pose_hand(0.5, 0.6, 0)
        self.assertEqual(flick(cls, hand), [])

    def test_fist_after_a_pose_stays_silent(self):
        # Real-camera bug: a fist moved right after a pointing pose reused the
        # stale pose votes and fired. The current frame being a fist must block it.
        cls = GestureClassifier()
        pointing = make_pose_hand(0.5, 0.6, 1)
        fist = make_pose_hand(0.5, 0.6, 0)
        unit = palm_scale(fist)
        for k in range(3):
            cls.update(pointing, k * FRAME_MS)
        events = []
        for k in range(5):
            events.extend(cls.update(
                shifted(fist, 0.4 * unit * (k + 1), 0.0),
                (3 + k) * FRAME_MS))
        self.assertEqual(events, [])


class PoseStabilityTest(unittest.TestCase):
    def test_current_frame_pose_decides_direction(self):
        # Current-frame-led rule: even though the pose window still contains
        # older 3-finger frames, a flick whose current frame is 4 fingers fires
        # RIGHT (the pose visible right now), not the window's plurality.
        cls = GestureClassifier()
        hand3 = make_pose_hand(0.5, 0.6, 3)
        hand4 = make_pose_hand(0.5, 0.6, 4)
        unit = palm_scale(hand3)
        for k in range(4):
            cls.update(hand3, k * FRAME_MS)
        events = []
        for k in range(4):
            events.extend(cls.update(
                shifted(hand4, 0.4 * unit * (k + 1), 0.0),
                (4 + k) * FRAME_MS))
        self.assertTrue(events)
        self.assertTrue(all(e.direction == Direction.RIGHT for e in events))

    def test_single_jittery_frame_without_stable_window_does_not_fire(self):
        # The window still needs >= min_pose_frames pointing samples, so one
        # isolated pointing frame cannot trigger on its own.
        cls = GestureClassifier()
        hand1 = make_pose_hand(0.5, 0.6, 1)
        unit = palm_scale(hand1)
        # One still frame, then an immediate fast move: only two pointing
        # frames exist (< 3 required), so nothing fires.
        cls.update(hand1, 0)
        events = cls.update(shifted(hand1, 0.8 * unit, 0.0), FRAME_MS)
        self.assertEqual(events, [])

    def test_pose_switch_then_stable_new_pose_fires(self):
        # After switching to a new pose and holding it, the current-frame pose
        # drives the next flick immediately once the window is stable.
        cls = GestureClassifier()
        hand3 = make_pose_hand(0.5, 0.6, 3)
        unit = palm_scale(hand3)
        for k in range(6):
            cls.update(hand3, k * FRAME_MS)
        events = []
        for k in range(4):
            events.extend(cls.update(
                shifted(hand3, 0.4 * unit * (k + 1), 0),
                (6 + k) * FRAME_MS))
        self.assertEqual([e.direction for e in events], [Direction.LEFT])

    def test_single_frame_motion_jitter_does_not_change_direction(self):
        # A stable 2-finger hand flick whose middle frame is briefly misread
        # as 1 finger must still fire DOWN, never UP: the continuity gate
        # requires the current pose to recur in the recent pointing frames.
        cls = GestureClassifier()
        hand2 = make_pose_hand(0.5, 0.6, 2)
        hand1 = make_pose_hand(0.5, 0.6, 1)
        unit = palm_scale(hand2)
        for k in range(3):
            cls.update(hand2, k * FRAME_MS)
        events = []
        for k in range(5):
            hand = hand1 if k == 2 else hand2  # one jitter frame
            events.extend(cls.update(
                shifted(hand, 0.4 * unit * (k + 1), 0),
                (3 + k) * FRAME_MS))
        self.assertTrue(events)
        self.assertTrue(all(e.direction == Direction.DOWN for e in events))


class ReArmAndCooldownTest(unittest.TestCase):
    def test_one_flick_one_event_until_rest_re_arms(self):
        cls = GestureClassifier()
        hand = make_pose_hand(0.5, 0.6, 1)
        first = flick(cls, hand)
        self.assertEqual(len(first), 1)
        # Keep moving without resting: no second event even past the cooldown.
        unit = palm_scale(hand)
        events = []
        t = 6 * FRAME_MS
        for k in range(1, 10):
            events.extend(cls.update(
                shifted(hand, 0.4 * unit * k, 0.0), t + k * FRAME_MS))
        self.assertEqual(events, [])
        self.assertFalse(cls.armed)

    def test_rest_re_arms_and_a_second_flick_fires(self):
        cls = GestureClassifier()
        cfg = ClassifierConfig()
        hand = make_pose_hand(0.5, 0.6, 2)
        self.assertEqual(len(flick(cls, hand)), 1)
        # Rest long enough to both re-arm (still_ms) and clear the cooldown.
        rest_ms = max(cfg.still_ms, cfg.cooldown_ms) + 150
        _, t = rest(cls, hand, rest_ms, 6 * FRAME_MS)
        self.assertTrue(cls.armed)
        second = flick(cls, hand, start_ms=t)
        self.assertEqual(len(second), 1)
        self.assertEqual(second[0].direction, Direction.DOWN)

    def test_hand_loss_clears_the_window(self):
        cls = GestureClassifier()
        hand = make_pose_hand(0.5, 0.6, 1)
        cls.update(hand, 0)
        cls.update(shifted(hand, 0.02, 0.0), FRAME_MS)
        # A long gap with no hand drops all samples.
        cls.update(None, FRAME_MS + ClassifierConfig().gap_ms + 50)
        self.assertEqual(len(cls._samples), 0)


class JitterTest(unittest.TestCase):
    def test_single_jumpy_frame_does_not_fire(self):
        cls = GestureClassifier()
        hand = make_pose_hand(0.5, 0.6, 1)
        unit = palm_scale(hand)
        cls.update(hand, 0)
        # One large jump on the very next frame: span is below min_span_ms path
        # once the window rolls, and a single frame cannot build a valid flick.
        events = cls.update(shifted(hand, 2.0 * unit, 0.0), FRAME_MS)
        self.assertEqual(events, [])


if __name__ == "__main__":
    unittest.main(verbosity=2)
