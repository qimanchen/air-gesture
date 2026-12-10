"""Manually-segmented diagnostic capture for the hand-pose-encoding paradigm.

Each scene waits for SPACE, records to its own CSV under
tmp/air_gesture/scenes/diag_<scene>.csv, and advances on N. It logs the encoded
finger count/direction plus window-level flick metrics, so real-camera behaviour
of the new paradigm can be analysed without touching the classifier internals.
Keys: SPACE start, N next scene, Q quit.
"""

import argparse
import csv
import os
import time

import cv2

from camera_utils import open_warmed_camera
from classifier import ClassifierConfig, GestureClassifier
from hand_tracker import HandTracker
from landmarks import FINGER_TIPS, fingertip_centroid, palm_scale

MODEL = os.path.abspath(os.path.join(
    os.path.dirname(__file__), "..", "models", "hand_landmarker.task"))
OUT_DIR = os.path.abspath(os.path.join(
    os.path.dirname(__file__), "..", "..", "..", "..",
    "tmp", "air_gesture", "scenes"))
WINDOW_NAME = "diag per-scene (q quit)"

# (scene id, on-screen instruction)
SCENES = (
    ("one_up", "show 1 finger, flick any direction -> expect UP"),
    ("two_down", "show 2 fingers, flick -> expect DOWN"),
    ("three_left", "show 3 fingers, flick -> expect LEFT"),
    ("four_right", "show 4 fingers, flick -> expect RIGHT"),
    ("fist_no_event", "make a fist and move -> expect no event"),
)
HEADER = ["ts", "finger_count", "direction", "nx", "ny", "palm",
          "ready", "travel_palms", "speed", "span_ms", "armed", "event"]
KEY_SPACE, KEY_N, KEY_Q = 32, 110, 113


def draw_hud(frame, lines):
    cv2.rectangle(frame, (0, 0), (frame.shape[1], 82), (0, 0, 0), -1)
    for i, (text, color) in enumerate(lines):
        cv2.putText(frame, text, (12, 28 + i * 28),
                    cv2.FONT_HERSHEY_SIMPLEX, 0.62, color, 2)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--scenes", default="")
    args = parser.parse_args()
    wanted = [s.strip() for s in args.scenes.split(",") if s.strip()]
    scenes = [s for s in SCENES if not wanted or s[0] in wanted]
    if not scenes:
        raise SystemExit("no matching scene; choices: "
                         + ",".join(s[0] for s in SCENES))

    os.makedirs(OUT_DIR, exist_ok=True)
    print("[startup] opening camera...", flush=True)
    capture = open_warmed_camera(WINDOW_NAME, "air_gesture diag")
    print("[startup] camera warm, loading model...", flush=True)
    tracker = HandTracker(MODEL)
    config = ClassifierConfig()
    print("[startup] ready", flush=True)
    quit_all = False

    try:
        for scene_index, (scene_id, instruction) in enumerate(scenes):
            classifier = GestureClassifier(config)
            csv_path = os.path.join(OUT_DIR, "diag_{}.csv".format(scene_id))
            csv_file = writer = None
            recording = False
            scene_start = time.monotonic()
            event_count = 0

            while True:
                ok, frame = capture.read()
                if not ok:
                    break
                height, width = frame.shape[:2]
                aspect = width / height
                ts = int((time.monotonic() - scene_start) * 1000)
                points = tracker.detect(frame, ts)

                event_name = ""
                row = None
                if points is not None:
                    events = classifier.update(points, ts)
                    if events:
                        event_name = events[-1].direction.value
                        event_count += 1
                    pose = classifier.current_pose
                    cx, cy = fingertip_centroid(points)
                    unit = palm_scale(points)
                    ready, travel, speed, span = classifier.last_metrics

                    def to_px(pt):
                        return int(pt[0] / aspect * width), int(pt[1] * height)

                    cv2.circle(frame, to_px((cx, cy, 0.0)), 8, (0, 128, 255), -1)
                    for tip in FINGER_TIPS:
                        cv2.circle(frame, to_px(points[tip]), 4, (0, 200, 0), -1)
                    row = [ts, pose.finger_count, pose.direction or "",
                           round(cx / unit, 3), round(cy / unit, 3),
                           round(unit, 4), int(ready), round(travel, 3),
                           round(speed, 2), span, int(classifier.armed), event_name]
                    if recording:
                        writer.writerow(row)

                if recording:
                    draw_hud(frame, [
                        ("REC {}/{} {} events={}".format(
                            scene_index + 1, len(scenes), scene_id, event_count),
                         (0, 255, 255)),
                        (instruction, (255, 255, 255)),
                        ("N=next  Q=quit", (0, 255, 0) if not event_count else (0, 0, 255)),
                    ])
                else:
                    draw_hud(frame, [
                        ("READY {}/{} {}".format(
                            scene_index + 1, len(scenes), scene_id), (0, 165, 255)),
                        (instruction, (255, 255, 255)),
                        ("SPACE=start  Q=quit", (200, 200, 200)),
                    ])

                cv2.imshow(WINDOW_NAME, frame)
                key = cv2.waitKey(1) & 0xFF
                if key == KEY_Q:
                    quit_all = True
                    break
                if key == KEY_SPACE and not recording:
                    csv_file = open(csv_path, "w", newline="", encoding="utf-8")
                    writer = csv.writer(csv_file)
                    writer.writerow(HEADER)
                    recording = True
                    scene_start = time.monotonic()
                    classifier = GestureClassifier(config)
                    event_count = 0
                elif key == KEY_N and recording:
                    csv_file.close()
                    print("SCENE_DONE {} events={}".format(scene_id, event_count),
                          flush=True)
                    break

            if csv_file is not None and not csv_file.closed:
                csv_file.close()
            if quit_all:
                break
    finally:
        tracker.close()
        capture.release()
        cv2.destroyAllWindows()
        cv2.waitKey(1)
    print("ALL_SCENES_DONE " + OUT_DIR, flush=True)


if __name__ == "__main__":
    main()
