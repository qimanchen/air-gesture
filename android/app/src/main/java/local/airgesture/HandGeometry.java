package local.airgesture;

/**
 * MediaPipe landmark constants and pure 3D geometry, ported from pc/landmarks.py.
 * Points are double[3] arrays. Dependency-free so the pose classifier and any
 * future flick detector can share it without an Android/framework dependency.
 */
public final class HandGeometry {
    public static final int WRIST = 0;
    public static final int PALM_CENTER = 9; // middle-finger MCP, palm-scale reference
    public static final int[] FINGER_TIPS = {8, 12, 16, 20}; // index..pinky
    public static final int[] FINGER_PIPS = {6, 10, 14, 18};
    public static final int[] FINGER_MCPS = {5, 9, 13, 17};

    private HandGeometry() {
    }

    /**
     * Mirror (selfie view) plus isotropic aspect correction, matching
     * pc/hand_tracker.py: x' = (1 - x) * aspect, y' = y, z' = z. After this, one
     * unit equals one frame height and Euclidean distances are comparable across
     * axes. The 1.05 / 140-degree thresholds were tuned in this coordinate system,
     * so every classified frame must pass through this transform first.
     */
    public static double[][] toIsotropic(double[][] raw, double aspect) {
        double[][] out = new double[raw.length][3];
        for (int i = 0; i < raw.length; i++) {
            out[i][0] = (1.0 - raw[i][0]) * aspect;
            out[i][1] = raw[i][1];
            out[i][2] = raw[i][2];
        }
        return out;
    }

    public static double distance3d(double[] a, double[] b) {
        double dx = a[0] - b[0];
        double dy = a[1] - b[1];
        double dz = a[2] - b[2];
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * Angle at the PIP joint (MCP-PIP-TIP), in degrees. A straight finger is near
     * 180; a curled finger is well below. 3D points keep this robust when the back
     * of the hand faces the camera, where wrist-distance ratios alone misread a
     * bent fingertip as extended.
     */
    public static double jointAngle(double[][] p, int mcp, int pip, int tip) {
        double ux = p[mcp][0] - p[pip][0];
        double uy = p[mcp][1] - p[pip][1];
        double uz = p[mcp][2] - p[pip][2];
        double vx = p[tip][0] - p[pip][0];
        double vy = p[tip][1] - p[pip][1];
        double vz = p[tip][2] - p[pip][2];
        double denom = Math.sqrt(ux * ux + uy * uy + uz * uz)
                * Math.sqrt(vx * vx + vy * vy + vz * vz);
        if (denom <= 1e-9) {
            return 0.0;
        }
        double cosine = (ux * vx + uy * vy + uz * vz) / denom;
        if (cosine > 1.0) {
            cosine = 1.0;
        } else if (cosine < -1.0) {
            cosine = -1.0;
        }
        return Math.toDegrees(Math.acos(cosine));
    }

    /** Wrist-to-palm-centre distance; the normalisation unit (one "palm"). */
    public static double palmScale(double[][] p) {
        return Math.max(distance3d(p[WRIST], p[PALM_CENTER]), 1e-6);
    }

    /** Centroid of the four fingertips in the isotropic (x, y) plane. */
    public static double[] fingertipCentroid(double[][] p) {
        double sx = 0.0;
        double sy = 0.0;
        for (int idx : FINGER_TIPS) {
            sx += p[idx][0];
            sy += p[idx][1];
        }
        int n = FINGER_TIPS.length;
        return new double[]{sx / n, sy / n};
    }
}
