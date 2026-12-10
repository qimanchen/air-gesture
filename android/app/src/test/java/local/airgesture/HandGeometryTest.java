package local.airgesture;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Pure-JVM checks for the geometry port of pc/landmarks.py + hand_tracker.py. */
public class HandGeometryTest {

    @Test
    public void distance3dMatchesEuclidean() {
        double[] a = {0, 0, 0};
        double[] b = {3, 4, 0};
        assertEquals(5.0, HandGeometry.distance3d(a, b), 1e-9);
    }

    @Test
    public void jointAngleIs180WhenCollinearAnd90WhenPerpendicular() {
        double[][] p = new double[21][3];
        p[5] = new double[]{0, 0, 0};
        p[6] = new double[]{1, 0, 0};
        p[8] = new double[]{2, 0, 0};
        assertEquals(180.0, HandGeometry.jointAngle(p, 5, 6, 8), 1e-9);

        p[8] = new double[]{1, 1, 0};
        assertEquals(90.0, HandGeometry.jointAngle(p, 5, 6, 8), 1e-9);
    }

    @Test
    public void toIsotropicMirrorsXAndAppliesAspect() {
        // Mirrors x (selfie view) then scales by aspect; y and z pass through.
        double[][] raw = {{0.25, 0.5, 0.1}};
        double aspect = 4.0 / 3.0;
        double[][] out = HandGeometry.toIsotropic(raw, aspect);
        assertEquals(0.75 * aspect, out[0][0], 1e-9);
        assertEquals(0.5, out[0][1], 1e-9);
        assertEquals(0.1, out[0][2], 1e-9);
    }

    @Test
    public void palmScaleIsWristToPalmCenter() {
        double[][] p = new double[21][3];
        p[HandGeometry.WRIST] = new double[]{0, 0, 0};
        p[HandGeometry.PALM_CENTER] = new double[]{0, 0.6, 0.8};
        assertEquals(1.0, HandGeometry.palmScale(p), 1e-9);
    }
}
