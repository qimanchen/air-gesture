package local.airgesture;

import java.util.ArrayList;
import java.util.List;

/**
 * Synthetic-hand helpers ported from pc/test_classifier.py. Hands are built in
 * isotropic coordinates (the same space the classifier consumes), so no camera or
 * Android dependency is needed. A generated hand has palm scale 0.03.
 */
final class TestHands {
    static final long FRAME_MS = 33;
    private static final int LANDMARK_COUNT = 21;
    private static final double[] ANGLES = {1.20, 1.45, 1.70, 1.95};
    private static final int[][] FINGERS = {{5, 6, 8}, {9, 10, 12}, {13, 14, 16}, {17, 18, 20}};

    private TestHands() {
    }

    /** A hand whose first fingerCount fingers are extended, the rest curled. */
    static double[][] makePoseHand(double wristX, double wristY, int fingerCount) {
        double[][] points = new double[LANDMARK_COUNT][3];
        points[0] = new double[]{wristX, wristY, 0.0};
        for (int i = 0; i < 4; i++) {
            double ux = Math.cos(ANGLES[i]);
            double uy = Math.sin(ANGLES[i]);
            int mcp = FINGERS[i][0];
            int pip = FINGERS[i][1];
            int tip = FINGERS[i][2];
            points[mcp] = new double[]{wristX + 0.03 * ux, wristY + 0.03 * uy, 0.0};
            points[pip] = new double[]{wristX + 0.06 * ux, wristY + 0.06 * uy, 0.0};
            double tipRadius = i < fingerCount ? 0.10 : 0.04;
            points[tip] = new double[]{wristX + tipRadius * ux, wristY + tipRadius * uy, 0.0};
        }
        return points;
    }

    static double[][] shifted(double[][] hand, double dx, double dy) {
        double[][] out = new double[hand.length][3];
        for (int i = 0; i < hand.length; i++) {
            out[i] = new double[]{hand[i][0] + dx, hand[i][1] + dy, hand[i][2]};
        }
        return out;
    }

    /** Two still frames to establish the baseline, then a fast horizontal flick. */
    static List<GestureEvent> flick(FlickDetector detector, double[][] hand) {
        return flick(detector, hand, 4, 0.4, 0);
    }

    static List<GestureEvent> flick(FlickDetector detector, double[][] hand, int frames,
                                    double stepPalms, long startMs) {
        double unit = HandGeometry.palmScale(hand);
        double step = stepPalms * unit;
        List<GestureEvent> events = new ArrayList<>();
        for (int k = 0; k < 2; k++) {
            events.addAll(detector.update(hand, startMs + k * FRAME_MS));
        }
        for (int k = 0; k < frames; k++) {
            events.addAll(detector.update(
                    shifted(hand, step * (k + 1), 0.0),
                    startMs + (2 + k) * FRAME_MS));
        }
        return events;
    }

    /** Hold the hand still so the detector can re-arm; returns the ending timestamp. */
    static long rest(FlickDetector detector, double[][] hand, long ms, long startMs) {
        int frames = (int) Math.max(1, ms / FRAME_MS);
        for (int k = 0; k < frames; k++) {
            detector.update(hand, startMs + k * FRAME_MS);
        }
        return startMs + (long) frames * FRAME_MS;
    }
}
