"""Camera opening with a visible warm-up window.

The built-in AVStream camera blocks for 1-3 s on its first frames after every
open (measured: two ~1 s DSHOW frames, one ~2.8 s MSMF frame). Creating the
window only after the first read therefore looks like "no window popped up".
This module shows the window first and warms the camera behind it.
"""

import time

import cv2

WARMUP_TIMEOUT_S = 10
MIN_BRIGHT_FRAMES = 2


def open_warmed_camera(window_name, hint, index=0, width=640, height=480):
    """Open the camera, showing hint in the window until bright frames flow."""
    import numpy

    cv2.namedWindow(window_name, cv2.WINDOW_NORMAL)
    canvas = numpy.zeros((height, width, 3), dtype="uint8")
    cv2.putText(canvas, hint + " - starting camera...", (24, 240),
                cv2.FONT_HERSHEY_SIMPLEX, 0.8, (255, 255, 255), 2)
    cv2.imshow(window_name, canvas)
    cv2.waitKey(1)

    cap = cv2.VideoCapture(index, cv2.CAP_DSHOW)
    cap.set(cv2.CAP_PROP_FRAME_WIDTH, width)
    cap.set(cv2.CAP_PROP_FRAME_HEIGHT, height)
    cap.set(cv2.CAP_PROP_BUFFERSIZE, 1)
    if not cap.isOpened():
        raise SystemExit("cannot open camera {}".format(index))

    deadline = time.monotonic() + WARMUP_TIMEOUT_S
    bright = 0
    frame = None
    while time.monotonic() < deadline:
        ok, frame = cap.read()
        if ok and frame is not None and frame.mean() > 5:
            bright += 1
            if bright >= MIN_BRIGHT_FRAMES:
                return cap
        warming = numpy.zeros((height, width, 3), dtype="uint8")
        cv2.putText(warming, hint + " - warming up camera...", (24, 240),
                    cv2.FONT_HERSHEY_SIMPLEX, 0.8, (200, 200, 200), 2)
        cv2.imshow(window_name, warming)
        cv2.waitKey(1)
    # Best effort: let the caller decide what to do with a still-dark camera.
    return cap
