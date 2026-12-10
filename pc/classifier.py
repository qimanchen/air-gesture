"""Flick detector built on the hand-pose-encoding paradigm.

Direction comes from the hand pose (1-4 extended fingers -> UP/DOWN/LEFT/RIGHT,
see hand_pose.py), never from the physical movement direction. A fast fingertip
flick only triggers whatever direction the current pose encodes. This removes
the return-half and projection problems that plagued motion-direction schemes:
flicking up or down with the same pose fires the same event.

Mechanism ported from the open-source dumscrl FlickDetector (validated by its
own unit tests), adapted to our isotropic coordinates:

- a fixed ~200 ms sample window; speed is window travel over span, so a single
  jumpy landmark cannot open a flick (min span is also enforced);
- distances are normalised by the wrist-to-palm length ("palms"), so distance
  from the camera does not change the thresholds;
- after a flick the detector disarms and only re-arms once the hand rests for
  a moment, so one flick yields one event even though the finger returns;
- the direction is the majority encoded pose over a ~400 ms window, which
  tolerates frames where the moving fingers blur or curl into a fist.

This module is pure logic over landmark tuples and has no third-party dependency.
"""

from collections import deque
from dataclasses import dataclass
from enum import Enum

from hand_pose import classify_pose
from landmarks import fingertip_centroid, palm_scale


class Direction(Enum):
    UP = "UP"
    DOWN = "DOWN"
    LEFT = "LEFT"
    RIGHT = "RIGHT"


_STRING_TO_DIRECTION = {d.value: d for d in Direction}


@dataclass(frozen=True)
class GestureEvent:
    direction: Direction
    timestamp_ms: int
    distance: float       # window travel in palms
    finger_count: int     # encoded pose that produced the direction


@dataclass
class ClassifierConfig:
    # Sample window over which travel/speed are measured.
    window_ms: int = 200
    # Window of recent poses used to vote on the encoded direction.
    pose_window_ms: int = 400
    # A flick must span at least this long, so one jumpy frame is never enough.
    min_span_ms: int = 60
    # Minimum window speed and travel, in palms per second / palms.
    min_speed: float = 4.0
    min_travel_palms: float = 0.6
    # Below this recent speed the hand counts as coming to rest; after still_ms
    # of rest the detector re-arms for the next flick.
    still_speed: float = 1.5
    still_ms: int = 150
    # A hand missing longer than this clears all windows.
    gap_ms: int = 300
    # Minimum encoded-pose frames inside the pose window for a valid direction.
    min_pose_frames: int = 3
    # Continuity confirmation: the current pose must appear at least this many
    # times among the most recent N pointing frames, rejecting single-frame
    # jitter during motion while keeping pose switches responsive.
    continuity_frames: int = 3
    continuity_min_hits: int = 2
    # Silence after a fired event.
    cooldown_ms: int = 600
    # Forwarded to hand_pose for the per-finger extension test.
    open_finger_ratio: float = 1.05


class GestureClassifier:
    """Hand-pose-encoded flick detector with rest-based re-arming."""

    def __init__(self, config: ClassifierConfig = None):
        self.config = config or ClassifierConfig()
        self._samples = deque()   # (t, x, y, nx, ny)
        self._poses = deque()     # (t, direction_string_or_None)
        self._last_seen = None
        self._cooldown_until = 0
        self._armed = True
        self._still_since = -1
        self._last_pose = None
        self._motion_ready = (False, 0.0, 0.0, 0)

    # ---- read-only views for the UI / diagnostics ----

    @property
    def anchor(self):
        """First sample of the current window, in isotropic coords (UI circle)."""
        return (self._samples[0][1], self._samples[0][2]) if self._samples else None

    @property
    def swiping(self) -> bool:
        """True while the current window already meets the flick motion gates."""
        return self._motion_ready[0]

    @property
    def armed(self) -> bool:
        return self._armed

    @property
    def current_pose(self):
        return self._last_pose

    @property
    def last_metrics(self):
        """(ready, travel_palms, speed_palms_per_s, span_ms) of the current window."""
        return self._motion_ready

    def cooldown_remaining_ms(self, timestamp_ms: int) -> int:
        return max(0, self._cooldown_until - timestamp_ms)

    def update(self, landmarks, timestamp_ms: int):
        if landmarks is None:
            if self._last_seen is not None \
                    and timestamp_ms - self._last_seen > self.config.gap_ms:
                self._samples.clear()
                self._poses.clear()
                self._still_since = -1
            self._last_seen = timestamp_ms
            return []
        if self._last_seen is not None \
                and timestamp_ms - self._last_seen > self.config.gap_ms:
            self._samples.clear()
            self._poses.clear()
            self._still_since = -1
        self._last_seen = timestamp_ms

        pose = classify_pose(landmarks, self.config.open_finger_ratio)
        self._last_pose = pose

        x, y = fingertip_centroid(landmarks)
        unit = palm_scale(landmarks)
        nx, ny = x / unit, y / unit
        self._samples.append((timestamp_ms, x, y, nx, ny))
        # Only pointing frames enter the pose queue, mirroring dumscrl: a fist
        # or open-palm frame must not linger as stale votes that could fire later.
        if pose.direction is not None:
            self._poses.append((timestamp_ms, pose.direction))
        while self._samples and timestamp_ms - self._samples[0][0] > self.config.window_ms:
            self._samples.popleft()
        while self._poses and timestamp_ms - self._poses[0][0] > self.config.pose_window_ms:
            self._poses.popleft()

        self._update_rest(timestamp_ms, nx, ny)
        if not self._armed and self._still_since >= 0 \
                and timestamp_ms - self._still_since >= self.config.still_ms:
            self._armed = True

        # Current-frame-led direction with a short continuity confirmation.
        # The pose visible now decides, but it must also appear in the recent
        # pointing frames, so a one-frame jitter during motion (a 2-finger hand
        # briefly read as 1) cannot fire the wrong direction. A genuine switch
        # passes on its second frame (~one camera interval), staying crisp.
        if not self._has_stable_pose() or not self._pose_is_continuous(pose.direction):
            return []
        ready, travel, speed, span = self._motion_metrics(timestamp_ms)
        self._motion_ready = (ready, travel, speed, span)

        # The current frame must itself be a pointing hand: historical votes
        # alone can never fire, so a fist moving right after a pose stays silent.
        if not ready or not self._armed \
                or not pose.is_pointing \
                or timestamp_ms < self._cooldown_until:
            return []

        event = GestureEvent(
            direction=_STRING_TO_DIRECTION[pose.direction],
            timestamp_ms=timestamp_ms,
            distance=travel,
            finger_count=pose.finger_count,
        )
        self._cooldown_until = timestamp_ms + self.config.cooldown_ms
        self._armed = False
        self._still_since = -1
        # Keep the current sample as the start of the next window.
        first = self._samples[-1]
        self._samples.clear()
        self._samples.append(first)
        return [event]

    def _update_rest(self, timestamp_ms, nx, ny):
        # Recent speed over at most ~100 ms, matching the reference detector.
        reference = None
        for sample in reversed(self._samples):
            if timestamp_ms - sample[0] <= 100:
                reference = sample
            else:
                break
        if reference is None:
            return
        dt = max(timestamp_ms - reference[0], 1) / 1000.0
        recent = ((nx - reference[3]) ** 2 + (ny - reference[4]) ** 2) ** 0.5 / dt
        if recent < self.config.still_speed:
            if self._still_since < 0:
                self._still_since = reference[0]
        else:
            self._still_since = -1

    def _has_stable_pose(self):
        # Validity filter only: the recent window must contain enough pointing
        # frames so a single jittery frame cannot trigger. Direction itself is
        # read from the current frame, not voted, keeping pose switches crisp.
        return len(self._poses) >= self.config.min_pose_frames

    def _pose_is_continuous(self, direction):
        # The current pose must recur in the most recent pointing frames, so a
        # one-frame motion jitter cannot change the fired direction.
        recent = list(self._poses)[-self.config.continuity_frames:]
        hits = sum(1 for _t, d in recent if d == direction)
        return hits >= self.config.continuity_min_hits

    def _motion_metrics(self, timestamp_ms):
        if len(self._samples) < 2:
            return False, 0.0, 0.0, 0
        first = self._samples[0]
        span = timestamp_ms - first[0]
        if span < self.config.min_span_ms:
            return False, 0.0, 0.0, span
        last = self._samples[-1]
        travel = ((last[3] - first[3]) ** 2 + (last[4] - first[4]) ** 2) ** 0.5
        speed = travel * 1000.0 / span if span > 0 else 0.0
        ready = speed >= self.config.min_speed \
            and travel >= self.config.min_travel_palms
        return ready, travel, speed, span
