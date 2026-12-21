package pl.gyrowallpaper;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation;
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentationResult;
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenter;
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.FloatBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class SubjectLayers {
    interface Callback {
        void onFinished(boolean success, String message);
    }

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private SubjectLayers() { }

    static void process(Context context, Bitmap source, File backgroundFile,
                        File foregroundFile, Callback callback) {
        SubjectSegmenterOptions options = new SubjectSegmenterOptions.Builder()
                .enableForegroundConfidenceMask()
                .build();
        SubjectSegmenter segmenter = SubjectSegmentation.getClient(options);

        try {
            InputImage input = InputImage.fromBitmap(source, 0);
            segmenter.process(input)
                    .addOnSuccessListener(result -> WORKER.execute(() -> {
                        boolean success = false;
                        String message = "Nie udało się oddzielić obiektu. Zostanie użyta zwykła paralaksa.";
                        try {
                            createLayers(source, result, backgroundFile, foregroundFile);
                            success = true;
                            message = "Obiekt oddzielony przez AI. Efekt warstwowy jest gotowy.";
                        } catch (Exception e) {
                            deleteQuietly(backgroundFile);
                            deleteQuietly(foregroundFile);
                        } finally {
                            if (!source.isRecycled()) source.recycle();
                            segmenter.close();
                        }
                        boolean finalSuccess = success;
                        String finalMessage = message;
                        MAIN.post(() -> callback.onFinished(finalSuccess, finalMessage));
                    }))
                    .addOnFailureListener(error -> {
                        if (!source.isRecycled()) source.recycle();
                        segmenter.close();
                        deleteQuietly(backgroundFile);
                        deleteQuietly(foregroundFile);
                        MAIN.post(() -> callback.onFinished(false,
                                "AI nie oddzieliło obiektu. Zostanie użyta zwykła paralaksa."));
                    });
        } catch (Exception e) {
            if (!source.isRecycled()) source.recycle();
            segmenter.close();
            deleteQuietly(backgroundFile);
            deleteQuietly(foregroundFile);
            MAIN.post(() -> callback.onFinished(false,
                    "Nie udało się uruchomić AI. Zostanie użyta zwykła paralaksa."));
        }
    }

    private static void createLayers(Bitmap source, SubjectSegmentationResult result,
                                     File backgroundFile, File foregroundFile) throws IOException {
        int width = source.getWidth();
        int height = source.getHeight();
        int count = width * height;
        FloatBuffer confidenceMask = result.getForegroundConfidenceMask();
        if (confidenceMask == null) {
            throw new IOException("Brak maski obiektu");
        }
        confidenceMask.rewind();
        if (confidenceMask.remaining() < count) {
            throw new IOException("Maska obiektu ma nieprawidłowy rozmiar");
        }

        float[] confidence = new float[count];
        confidenceMask.get(confidence, 0, count);

        int[] sourcePixels = new int[count];
        source.getPixels(sourcePixels, 0, width, 0, 0, width, height);

        int[] foregroundPixels = new int[count];
        boolean[] subjectMask = new boolean[count];
        int foregroundCount = 0;

        for (int i = 0; i < count; i++) {
            float value = clamp(confidence[i], 0f, 1f);
            int alpha = Math.round(smoothstep(0.10f, 0.82f, value) * 255f);
            int color = sourcePixels[i];
            foregroundPixels[i] = Color.argb(alpha, Color.red(color),
                    Color.green(color), Color.blue(color));
            subjectMask[i] = value > 0.18f;
            if (value > 0.5f) foregroundCount++;
        }

        // Reject obviously empty or over-segmented masks and keep a safe fallback.
        if (foregroundCount < count * 0.008f || foregroundCount > count * 0.94f) {
            throw new IOException("Nieprawidłowa maska obiektu");
        }

        // Fill the foreground hole in the background layer using nearby pixels from
        // the same scanline. This is a lightweight content-aware approximation,
        // not a full generative inpainting model.
        int[] backgroundPixels = sourcePixels.clone();
        for (int y = 0; y < height; y++) {
            int row = y * width;
            int x = 0;
            while (x < width) {
                if (!subjectMask[row + x]) {
                    x++;
                    continue;
                }

                int left = x;
                while (x < width && subjectMask[row + x]) x++;
                int right = x - 1;

                int leftSample = Math.max(0, left - 3);
                int rightSample = Math.min(width - 1, x + 2);
                boolean hasLeft = left > 0 && !subjectMask[row + leftSample];
                boolean hasRight = x < width && !subjectMask[row + rightSample];

                if (hasLeft && hasRight) {
                    int c1 = sourcePixels[row + leftSample];
                    int c2 = sourcePixels[row + rightSample];
                    int span = Math.max(1, right - left + 1);
                    for (int px = left; px <= right; px++) {
                        float t = (px - left + 1f) / (span + 1f);
                        backgroundPixels[row + px] = blend(c1, c2, t);
                    }
                } else {
                    int sample = hasLeft ? leftSample : (hasRight ? rightSample : -1);
                    if (sample >= 0) {
                        int color = sourcePixels[row + sample];
                        for (int px = left; px <= right; px++) backgroundPixels[row + px] = color;
                    }
                }
            }
        }

        Bitmap foreground = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        foreground.setPixels(foregroundPixels, 0, width, 0, 0, width, height);
        Bitmap background = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        background.setPixels(backgroundPixels, 0, width, 0, 0, width, height);

        File parent = backgroundFile.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Nie można utworzyć folderu");
        }
        try (FileOutputStream out = new FileOutputStream(backgroundFile)) {
            if (!background.compress(Bitmap.CompressFormat.JPEG, 94, out)) {
                throw new IOException("Nie można zapisać tła");
            }
        }
        try (FileOutputStream out = new FileOutputStream(foregroundFile)) {
            if (!foreground.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                throw new IOException("Nie można zapisać obiektu");
            }
        }

        foreground.recycle();
        background.recycle();
    }

    private static int blend(int first, int second, float amount) {
        int r = Math.round(Color.red(first) * (1f - amount) + Color.red(second) * amount);
        int g = Math.round(Color.green(first) * (1f - amount) + Color.green(second) * amount);
        int b = Math.round(Color.blue(first) * (1f - amount) + Color.blue(second) * amount);
        return Color.rgb(r, g, b);
    }

    private static float smoothstep(float edge0, float edge1, float value) {
        float t = clamp((value - edge0) / (edge1 - edge0), 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static void deleteQuietly(File file) {
        if (file != null && file.exists()) file.delete();
    }
}
