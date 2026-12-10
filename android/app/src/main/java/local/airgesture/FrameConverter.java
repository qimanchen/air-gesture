package local.airgesture;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;

import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;

import java.nio.ByteBuffer;

/**
 * Converts CameraX {@link ImageAnalysis} RGBA_8888 frames into a reusable Bitmap.
 * One instance is owned by the camera service and every call happens on the serial
 * analysis executor, so the returned Bitmap is only valid until the next call; the
 * landmarker consumes it synchronously inside the same frame. Reusing the storage
 * replaces a per-frame allocation of roughly width*height*4 bytes (~1.2 MB at
 * 640x480, about 30 MB/s of garbage at 25 fps) with two Bitmaps allocated once.
 * Android-bound (Bitmap/Canvas/ImageProxy), so not covered by JVM unit tests.
 */
final class FrameConverter {
    private Bitmap fullBitmap;
    private Bitmap frameBitmap;
    private Canvas canvas;
    private final Rect srcRect = new Rect();
    private final Rect dstRect = new Rect();

    Bitmap toBitmap(ImageProxy image) {
        ImageProxy.PlaneProxy plane = image.getPlanes()[0];
        ByteBuffer buffer = plane.getBuffer();
        int width = image.getWidth();
        int height = image.getHeight();
        int rowPadding = plane.getRowStride() - plane.getPixelStride() * width;

        ensureFullBitmap(width, height, rowPadding, plane.getPixelStride());
        buffer.rewind();
        fullBitmap.copyPixelsFromBuffer(buffer);

        if (rowPadding == 0) {
            return fullBitmap;
        }
        // Row padding makes the packed Bitmap wider than the frame; copy only the
        // valid left width*height region 1:1 into a correctly sized reusable Bitmap.
        ensureFrameBitmap(width, height);
        srcRect.set(0, 0, width, height);
        dstRect.set(0, 0, width, height);
        canvas.drawBitmap(fullBitmap, srcRect, dstRect, null);
        return frameBitmap;
    }

    private void ensureFullBitmap(int width, int height, int rowPadding, int pixelStride) {
        int fullWidth = width + rowPadding / pixelStride;
        if (fullBitmap == null || fullBitmap.getWidth() != fullWidth
                || fullBitmap.getHeight() != height) {
            fullBitmap = Bitmap.createBitmap(fullWidth, height, Bitmap.Config.ARGB_8888);
            frameBitmap = null;
            canvas = null;
        }
    }

    private void ensureFrameBitmap(int width, int height) {
        if (frameBitmap == null || frameBitmap.getWidth() != width
                || frameBitmap.getHeight() != height) {
            frameBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            canvas = new Canvas(frameBitmap);
        }
    }

    void close() {
        if (fullBitmap != null) {
            fullBitmap.recycle();
        }
        if (frameBitmap != null) {
            frameBitmap.recycle();
        }
        fullBitmap = null;
        frameBitmap = null;
        canvas = null;
    }
}
