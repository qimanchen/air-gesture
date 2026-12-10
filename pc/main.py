"""Webcam prototype for air-swipe gesture recognition.

Pipeline: Camera2-equivalent capture -> HandLandmarker -> GestureClassifier ->
on-screen events. The PC prototype only visualises events; it never sends input
to a phone. The future Android mapping layer (direction -> per-app gesture) is
deliberately absent here.

Keys: q = quit, f = toggle the skeleton overlay.
"""

import argparse
import os
import time

import cv2

from camera_utils import open_warmed_camera
from classifier import ClassifierConfig, GestureClassifier
from hand_pose import finger_angles
from hand_tracker import HandTracker
from landmarks import (
    FINGER_PIPS,
    FINGER_TIPS,
    WRIST,
    distance3d,
    palm_scale,
)

WINDOW_NAME = "air_gesture (q quit, f skeleton)"

# Canonical MediaPipe 21-point hand skeleton connections.
HAND_CONNECTIONS = (
    (0, 1), (1, 2), (2, 3), (3, 4),
    (0, 5), (5, 6), (6, 7), (7, 8),
    (5, 9), (9, 10), (10, 11), (11, 12),
    (9, 13), (13, 14), (14, 15), (15, 16),
    (13, 17), (17, 18), (18, 19), (19, 20),
    (0, 17),
)

EVENT_FLASH_MS = 800
DEFAULT_MODEL = os.path.abspath(os.path.join(
    os.path.dirname(__file__), "..", "models", "hand_landmarker.task"))


def to_pixel(point, width, height, aspect):
    """Inverse of the tracker's mirror + aspect correction, for drawing."""
    x_iso, y = point[0], point[1]
    return int(x_iso / aspect * width), int(y * height)


def parse_args():
    parser = argparse.ArgumentParser(description="Air swipe gesture prototype")
    parser.add_argument("--camera", type=int, default=0, help="camera index")
    parser.add_argument("--model", default=DEFAULT_MODEL, help="path to hand_landmarker.task")
    return parser.parse_args()


def main():
    args = parse_args()
    if not os.path.exists(args.model):
        raise SystemExit(
            "model file not found: " + args.model
            + "\nDownload it once (proxy may be needed):\n"
            + "  curl -L -o models/hand_landmarker.task "
            + "https://storage.googleapis.com/mediapipe-models/hand_landmarker/"
            + "hand_landmarker/float16/1/hand_landmarker.task")

    print("[startup] opening camera index {} ...".format(args.camera), flush=True)
    capture = open_warmed_camera(WINDOW_NAME, "air_gesture", index=args.camera)
    print("[startup] camera ready", flush=True)

    tracker = HandTracker(args.model)
    print("[startup] HandLandmarker ready, entering loop (q to quit)", flush=True)
    config = ClassifierConfig()
    classifier = GestureClassifier(config)
    show_skeleton = True
    flash = None  # (Direction, timestamp_ms)
    last_status = None
    mono_start = time.monotonic()
    fps_clock = mono_start
    fps_frames = 0
    fps = 0.0

    try:
        while True:
            ok, frame = capture.read()
            if not ok:
                break
            height, width = frame.shape[:2]
            aspect = width / height
            timestamp_ms = int((time.monotonic() - mono_start) * 1000)

            points = tracker.detect(frame, timestamp_ms)
            events = classifier.update(points, timestamp_ms)
            if events:
                ev = events[-1]
                flash = (ev.direction, timestamp_ms)
                print("[gesture] {} at {} ms fingers={} travel={:.2f} palms".format(
                    ev.direction.value, timestamp_ms, ev.finger_count, ev.distance))

            if show_skeleton and points is not None:
                for a, b in HAND_CONNECTIONS:
                    pa = to_pixel(points[a], width, height, aspect)
                    pb = to_pixel(points[b], width, height, aspect)
                    cv2.line(frame, pa, pb, (0, 200, 0), 2)
                for point in points:
                    cv2.circle(frame, to_pixel(point, width, height, aspect),
                               3, (0, 128, 255), -1)
                anchor = classifier.anchor
                if anchor is not None:
                    center = to_pixel(anchor, width, height, aspect)
                    # Trigger travel expressed in palms, converted to pixels via
                    # the current hand's wrist-to-palm length.
                    radius = int(config.min_travel_palms * palm_scale(points) * height)
                    cv2.circle(frame, center, radius, (255, 200, 0), 1)
                    cv2.circle(frame, center, 4, (255, 200, 0), -1)

            if points is None:
                status = "NO HAND"
            elif classifier.cooldown_remaining_ms(timestamp_ms) > 0:
                status = "COOLDOWN {}ms".format(
                    classifier.cooldown_remaining_ms(timestamp_ms))
            else:
                pose = classifier.current_pose
                if pose is not None and pose.is_pointing:
                    status = "{} fingers -> {}{}".format(
                        pose.finger_count, pose.direction,
                        "  FLICK!" if classifier.swiping else
                        ("" if classifier.armed else "  (rest to re-arm)"))
                    # Record the joint geometry whenever motion qualifies as a
                    # flick, including misreads where a curled/back-facing hand
                    # still reads 1 or 4 pointing fingers.
                    if classifier.swiping:
                        ratios = []
                        for pip, tip in zip(FINGER_PIPS, FINGER_TIPS):
                            denom = distance3d(points[pip], points[WRIST])
                            num = distance3d(points[tip], points[WRIST])
                            ratios.append(num / denom if denom > 0 else 0.0)
                        angles = finger_angles(points)
                        print("[pose-flick] count={} ratios={} angles={}".format(
                            pose.finger_count,
                            ["{:.2f}".format(r) for r in ratios],
                            ["{:.0f}".format(a) for a in angles]), flush=True)
                else:
                    bits = "".join("1" if e else "0" for e in pose.extended) \
                        if pose is not None else "----"
                    status = "fist/other ext={}".format(bits)
                # Per-finger extension readout exposes which finger a curled
                # fist is being misread as during fast motion.
                if pose is not None:
                    bits = "".join("1" if e else "0" for e in pose.extended)
                    detail = "I/M/R/P=" + bits
                    cv2.putText(frame, detail, (12, 60),
                                cv2.FONT_HERSHEY_SIMPLEX, 0.6, (0, 200, 255), 2)
            if status != last_status:
                print("[state] {} at {} ms".format(status, timestamp_ms), flush=True)
                last_status = status
            cv2.putText(frame, status, (12, 28), cv2.FONT_HERSHEY_SIMPLEX,
                        0.7, (255, 255, 255), 2)

            fps_frames += 1
            now = time.monotonic()
            if now - fps_clock >= 1.0:
                fps = fps_frames / (now - fps_clock)
                fps_clock = now
                fps_frames = 0
            cv2.putText(frame, "FPS {:.1f}".format(fps), (width - 110, 28),
                        cv2.FONT_HERSHEY_SIMPLEX, 0.6, (200, 200, 200), 1)

            if flash is not None and timestamp_ms - flash[1] < EVENT_FLASH_MS:
                cv2.putText(frame, flash[0].value, (width // 2 - 80, height // 2),
                            cv2.FONT_HERSHEY_SIMPLEX, 1.8, (0, 0, 255), 4)

            cv2.imshow(WINDOW_NAME, frame)
            key = cv2.waitKey(1) & 0xFF
            if key == ord("q"):
                break
            if key == ord("f"):
                show_skeleton = not show_skeleton
    finally:
        tracker.close()
        capture.release()
        cv2.destroyAllWindows()
        cv2.waitKey(1)


if __name__ == "__main__":
    main()
