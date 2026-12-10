package local.airgesture;

import android.content.Context;
import android.graphics.Bitmap;

import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.framework.image.MPImage;
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult;

import java.util.List;

/**
 * Thin wrapper around MediaPipe HandLandmarker in VIDEO mode. Mirrors
 * pc/hand_tracker.py: forces a strictly increasing timestamp (VIDEO mode rejects
 * equal timestamps) and returns isotropic double[21][3] points ready for the
 * geometry layer, or null when no hand is visible.
 */
public class HandLandmarkerRunner {
    private static final String MODEL_ASSET = "hand_landmarker.task";

    private final HandLandmarker landmarker;
    private long lastTimestampMs = -1;

    public HandLandmarkerRunner(Context context) {
        BaseOptions baseOptions = BaseOptions.builder()
                .setModelAssetPath(MODEL_ASSET)
                .build();
        HandLandmarker.HandLandmarkerOptions options =
                HandLandmarker.HandLandmarkerOptions.builder()
                        .setBaseOptions(baseOptions)
                        .setRunningMode(RunningMode.VIDEO)
                        .setNumHands(1)
                        .build();
        this.landmarker = HandLandmarker.createFromOptions(context, options);
    }

    /**
     * Run one video-frame detection.
     *
     * @param bitmap      RGBA camera frame
     * @param timestampMs frame timestamp in milliseconds
     * @return 21 isotropic (x, y, z) points, or null if no hand is detected
     */
    public double[][] detect(Bitmap bitmap, long timestampMs) {
        // Two frames inside one millisecond would otherwise collide; clamp onto a
        // strictly increasing sequence exactly like the PC tracker.
        timestampMs = Math.max(timestampMs, lastTimestampMs + 1);
        lastTimestampMs = timestampMs;

        MPImage image = new BitmapImageBuilder(bitmap).build();
        HandLandmarkerResult result = landmarker.detectForVideo(image, timestampMs);
        List<List<NormalizedLandmark>> hands = result.landmarks();
        if (hands.isEmpty()) {
            return null;
        }
        List<NormalizedLandmark> hand = hands.get(0);
        double[][] raw = new double[hand.size()][3];
        for (int i = 0; i < hand.size(); i++) {
            NormalizedLandmark lm = hand.get(i);
            raw[i][0] = lm.x();
            raw[i][1] = lm.y();
            raw[i][2] = lm.z();
        }
        double aspect = (double) bitmap.getWidth() / bitmap.getHeight();
        return HandGeometry.toIsotropic(raw, aspect);
    }

    public void close() {
        landmarker.close();
    }
}
