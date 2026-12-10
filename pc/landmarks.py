"""MediaPipe hand landmark constants and pure geometry helpers.

Kept dependency-free so both the hand-pose classifier and the flick detector
can import them without a cycle. Coordinates are the isotropic, user-facing
(x, y, z) tuples produced by hand_tracker.
"""

import math

# MediaPipe hand landmark indices.
WRIST = 0
PALM_CENTER = 9  # middle-finger MCP, used as the palm-scale reference
# Fingertips of index/middle/ring/pinky.
FINGER_TIPS = (8, 12, 16, 20)
# (MCP, PIP, TIP) per finger; the thumb is excluded (unstable geometry).
FINGERS = ((5, 6, 8), (9, 10, 12), (13, 14, 16), (17, 18, 20))
# Index of each finger's PIP joint, aligned with FINGER_TIPS.
FINGER_PIPS = (6, 10, 14, 18)


def distance3d(a, b) -> float:
    return math.sqrt((a[0] - b[0]) ** 2 + (a[1] - b[1]) ** 2 + (a[2] - b[2]) ** 2)


def palm_scale(landmarks) -> float:
    """Wrist-to-palm-centre distance; the normalisation unit (one 'palm')."""
    return max(distance3d(landmarks[WRIST], landmarks[PALM_CENTER]), 1e-6)


def fingertip_centroid(landmarks):
    """Centroid of the four fingertips in the isotropic (x, y) plane."""
    xs = ys = 0.0
    for index in FINGER_TIPS:
        xs += landmarks[index][0]
        ys += landmarks[index][1]
    n = len(FINGER_TIPS)
    return xs / n, ys / n
