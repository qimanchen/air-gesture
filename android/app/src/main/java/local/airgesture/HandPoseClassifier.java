package local.airgesture;

import java.util.Map;

/**
 * Hand-pose classification ported from pc/hand_pose.py. The number of extended
 * fingers (index..pinky, thumb excluded) encodes the intended direction:
 * 1->UP, 2->DOWN, 3->LEFT, 4->RIGHT. A fist (0) or any other count has no
 * direction and therefore can never fire. Pure logic over double[3] points.
 */
public final class HandPoseClassifier {
    public static final double OPEN_FINGER_RATIO = 1.05;
    public static final double MIN_STRAIGHT_ANGLE = 140.0;

    // Fixed by product decision 2026-12-08.
    private static final Map<Integer, Direction> POSE_DIRECTION = Map.of(
            1, Direction.UP,
            2, Direction.DOWN,
            3, Direction.LEFT,
            4, Direction.RIGHT);

    private HandPoseClassifier() {
    }

    /**
     * Per-finger extension requiring BOTH geometry signals:
     * 1. tip is farther from the wrist than the PIP by OPEN_FINGER_RATIO, and
     * 2. the PIP joint angle exceeds MIN_STRAIGHT_ANGLE.
     * The wrist ratio alone fails on a back-facing/curled hand; the angle gate
     * (real straight fingers measure ~160-179 deg, misreads 3-132 deg) blocks it.
     */
    public static boolean[] countExtendedFingers(double[][] p) {
        boolean[] extended = new boolean[4];
        double[] wrist = p[HandGeometry.WRIST];
        for (int i = 0; i < 4; i++) {
            int mcp = HandGeometry.FINGER_MCPS[i];
            int pip = HandGeometry.FINGER_PIPS[i];
            int tip = HandGeometry.FINGER_TIPS[i];
            double pipLen = HandGeometry.distance3d(p[pip], wrist);
            double tipLen = HandGeometry.distance3d(p[tip], wrist);
            boolean ratioOk = tipLen > OPEN_FINGER_RATIO * pipLen;
            boolean straight = HandGeometry.jointAngle(p, mcp, pip, tip) >= MIN_STRAIGHT_ANGLE;
            extended[i] = ratioOk && straight;
        }
        return extended;
    }

    public static HandPose classify(double[][] isotropicPoints) {
        boolean[] extended = countExtendedFingers(isotropicPoints);
        int count = 0;
        for (boolean e : extended) {
            if (e) {
                count++;
            }
        }
        return new HandPose(count, extended, POSE_DIRECTION.get(count));
    }
}
