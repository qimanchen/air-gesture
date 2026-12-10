"""MediaPipe HandLandmarker wrapper.

Emits 21 landmarks in user-facing, isotropic coordinates:
- x is mirrored so a hand moving toward the user's right increases x (selfie view);
- x is scaled by the frame aspect ratio so Euclidean distances are comparable
  across axes, with one unit equalling one frame height.

Everything vision-specific stays here; classifier.py only sees plain tuples.
"""

import cv2
import mediapipe as mp
from mediapipe.tasks import python as mp_python
from mediapipe.tasks.python import vision


class HandTracker:
    def __init__(self, model_path, num_hands=1):
        options = vision.HandLandmarkerOptions(
            base_options=mp_python.BaseOptions(model_asset_path=model_path),
            running_mode=vision.RunningMode.VIDEO,
            num_hands=num_hands)
        self._landmarker = vision.HandLandmarker.create_from_options(options)
        # VIDEO mode rejects equal timestamps, so two frames inside one millisecond
        # must be forced onto a strictly increasing sequence.
        self._last_ts = -1

    def detect(self, frame_bgr, timestamp_ms):
        """Return 21 (x, y, z) tuples, or None when no hand is visible."""
        landmarks, _handedness = self.detect_with_meta(frame_bgr, timestamp_ms)
        return landmarks

    def detect_with_meta(self, frame_bgr, timestamp_ms):
        """Return (landmarks, handedness); handedness is 'Left'/'Right' or None.

        Handedness comes from the unmirrored image, so under the selfie mirror
        applied to x it labels the physical hand, not the screen-side hand.
        """
        timestamp_ms = max(timestamp_ms, self._last_ts + 1)
        self._last_ts = timestamp_ms
        rgb = cv2.cvtColor(frame_bgr, cv2.COLOR_BGR2RGB)
        mp_image = mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb)
        result = self._landmarker.detect_for_video(mp_image, timestamp_ms)
        if not result.hand_landmarks:
            return None, None
        height, width = frame_bgr.shape[:2]
        aspect = width / height
        landmarks = result.hand_landmarks[0]
        points = [((1.0 - lm.x) * aspect, lm.y, lm.z) for lm in landmarks]
        handedness = None
        if result.handedness and result.handedness[0]:
            handedness = result.handedness[0][0].category_name
        return points, handedness

    def close(self):
        self._landmarker.close()
