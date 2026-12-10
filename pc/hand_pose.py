"""Hand-pose classification: how many fingers are extended, mapped to a direction.

The number of extended fingers (index..pinky, thumb excluded) encodes the
intended direction, so physical motion only has to trigger a flick and never
decides direction:

    1 finger -> UP      2 fingers -> DOWN
    3 fingers -> LEFT   4 fingers -> RIGHT

A fist (0) or any other shape produces no direction and therefore cannot fire.
Pure logic over landmark tuples, fully unit-testable.
"""

import math
from dataclasses import dataclass

from landmarks import FINGER_PIPS, FINGER_TIPS, WRIST, distance3d


# Finger count -> intended direction. Fixed by product decision 2026-12-08.
POSE_DIRECTION = {
    1: "UP",
    2: "DOWN",
    3: "LEFT",
    4: "RIGHT",
}


def joint_angle(landmarks, mcp, pip, tip) -> float:
    """Angle at the PIP joint (MCP-PIP-TIP), in degrees. A straight finger is
    near 180; a curled finger is well below. Using 3D points keeps this robust
    when the hand turns so its back faces the camera, where wrist-distance
    ratios alone can read a curled finger as extended."""
    ux = landmarks[mcp][0] - landmarks[pip][0]
    uy = landmarks[mcp][1] - landmarks[pip][1]
    uz = landmarks[mcp][2] - landmarks[pip][2]
    vx = landmarks[tip][0] - landmarks[pip][0]
    vy = landmarks[tip][1] - landmarks[pip][1]
    vz = landmarks[tip][2] - landmarks[pip][2]
    denom = math.sqrt(ux * ux + uy * uy + uz * uz) \
        * math.sqrt(vx * vx + vy * vy + vz * vz)
    if denom <= 1e-9:
        return 0.0
    cosine = max(-1.0, min(1.0, (ux * vx + uy * vy + uz * vz) / denom))
    return math.degrees(math.acos(cosine))


@dataclass(frozen=True)
class HandPose:
    finger_count: int          # extended fingers among index..pinky, 0-4
    extended: tuple           # per-finger bool aligned with FINGER_TIPS
    direction: str = None      # one of UP/DOWN/LEFT/RIGHT, or None

    @property
    def is_pointing(self) -> bool:
        """A pose that can drive a flick (one of the four encoded counts)."""
        return self.direction is not None


def count_extended_fingers(landmarks, open_finger_ratio: float = 1.05,
                           min_straight_angle: float = 140.0) -> tuple:
    """Per-finger extension requiring BOTH geometry signals.

    A finger counts as extended only when:
    1. its tip is farther from the wrist than its PIP by open_finger_ratio, and
    2. its PIP joint angle exceeds min_straight_angle.

    The wrist-distance ratio alone fails on a back-facing or curled hand, where
    perspective pushes a bent fingertip far from the wrist (real-camera data:
    misread fingers had ratios over the limit but joint angles of 3-132 deg).
    A truly straight finger measures ~160-179 deg, so the 140 gate matches the
    reference dumscrl HandPose while keeping normal gestures unaffected.
    """
    wrist = landmarks[WRIST]
    mcps = (5, 9, 13, 17)
    extended = []
    for mcp, pip, tip in zip(mcps, FINGER_PIPS, FINGER_TIPS):
        pip_len = distance3d(landmarks[pip], wrist)
        tip_len = distance3d(landmarks[tip], wrist)
        ratio_ok = tip_len > open_finger_ratio * pip_len
        straight = joint_angle(landmarks, mcp, pip, tip) >= min_straight_angle
        extended.append(ratio_ok and straight)
    return tuple(extended)


def classify_pose(landmarks, open_finger_ratio: float = 1.05) -> HandPose:
    extended = count_extended_fingers(landmarks, open_finger_ratio)
    count = sum(extended)
    return HandPose(
        finger_count=count,
        extended=extended,
        direction=POSE_DIRECTION.get(count),
    )


def finger_angles(landmarks):
    """PIP joint angle per finger (index..pinky), for diagnostic logging only."""
    mcps = (5, 9, 13, 17)
    return [joint_angle(landmarks, mcp, pip, tip)
            for mcp, pip, tip in zip(mcps, FINGER_PIPS, FINGER_TIPS)]
