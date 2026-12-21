package pl.gyrowallpaper;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.service.wallpaper.WallpaperService;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.SurfaceHolder;
import android.view.WindowManager;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;

public class Wall extends WallpaperService {
    static Bitmap decode(ContentResolver resolver, Uri uri) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream input = resolver.openInputStream(uri)) {
            if (input == null) throw new IOException("Nie można otworzyć obrazu");
            BitmapFactory.decodeStream(input, null, options);
        }
        if (options.outWidth <= 0 || options.outHeight <= 0) return null;

        int sample = 1;
        while (options.outWidth / sample > 2048 || options.outHeight / sample > 2048) {
            sample *= 2;
        }
        options.inJustDecodeBounds = false;
        options.inSampleSize = sample;
        try (InputStream input = resolver.openInputStream(uri)) {
            if (input == null) throw new IOException("Nie można ponownie otworzyć obrazu");
            return BitmapFactory.decodeStream(input, null, options);
        }
    }

    @Override
    public Engine onCreateEngine() {
        return new MotionEngine();
    }

    private final class MotionEngine extends Engine implements SensorEventListener {
        private final SensorManager sensors =
                (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        private final WindowManager windowManager =
                (WindowManager) getSystemService(WINDOW_SERVICE);
        private final Handler handler = new Handler(Looper.getMainLooper());
        private final Paint backgroundPaint =
                new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint foregroundPaint =
                new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

        private Bitmap background;
        private Bitmap foreground;
        private boolean visible;
        private boolean calibrated;
        private float baseRoll;
        private float basePitch;
        private float targetX;
        private float targetY;
        private float currentX;
        private float currentY;
        private float xOffset = 0.5f;
        private float yOffset = 0.5f;

        private final Runnable frame = this::drawFrame;

        @Override
        public void onVisibilityChanged(boolean isVisible) {
            visible = isVisible;
            if (isVisible) {
                loadWallpaper();
                calibrated = false;
                targetX = targetY = currentX = currentY = 0f;
                registerMotionSensor();
                handler.removeCallbacks(frame);
                handler.post(frame);
            } else {
                if (sensors != null) sensors.unregisterListener(this);
                handler.removeCallbacks(frame);
            }
        }

        @Override
        public void onOffsetsChanged(float x, float y, float xStep, float yStep,
                                     int xPixels, int yPixels) {
            xOffset = clamp(x, 0f, 1f);
            yOffset = clamp(y, 0f, 1f);
            drawFrame();
        }

        private void loadWallpaper() {
            File layeredBackground = new File(getFilesDir(), "wall_bg.jpg");
            File original = new File(getFilesDir(), "wall.jpg");
            File selected = layeredBackground.exists() ? layeredBackground : original;

            Bitmap newBackground = BitmapFactory.decodeFile(selected.getAbsolutePath());
            Bitmap newForeground = BitmapFactory.decodeFile(
                    new File(getFilesDir(), "wall_fg.png").getAbsolutePath());

            if (newBackground == null) {
                newBackground = BitmapFactory.decodeFile(original.getAbsolutePath());
                if (newForeground != null) {
                    newForeground.recycle();
                    newForeground = null;
                }
            }

            if (newBackground != null) {
                recycle(background);
                recycle(foreground);
                background = newBackground;
                foreground = newForeground;
            } else {
                recycle(newForeground);
            }
        }

        private void registerMotionSensor() {
            if (sensors == null) return;
            sensors.unregisterListener(this);
            Sensor sensor = sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
            if (sensor == null) sensor = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
            if (sensor != null) {
                sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME);
            }
        }

        @Override
        public void onSurfaceChanged(SurfaceHolder holder, int format, int width, int height) {
            super.onSurfaceChanged(holder, format, width, height);
            drawFrame();
        }

        @Override
        public void onSurfaceDestroyed(SurfaceHolder holder) {
            visible = false;
            if (sensors != null) sensors.unregisterListener(this);
            handler.removeCallbacks(frame);
            super.onSurfaceDestroyed(holder);
        }

        @Override
        public void onDestroy() {
            visible = false;
            if (sensors != null) sensors.unregisterListener(this);
            handler.removeCallbacks(frame);
            recycle(background);
            recycle(foreground);
            background = null;
            foreground = null;
            super.onDestroy();
        }

        private void recycle(Bitmap bitmap) {
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
        }

        @Override
        public void onSensorChanged(SensorEvent event) {
            if (event == null || event.values == null || event.values.length < 3) return;

            float[] rotationMatrix = new float[9];
            float[] remappedMatrix = new float[9];
            float[] orientation = new float[3];
            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values);

            int axisX = SensorManager.AXIS_X;
            int axisY = SensorManager.AXIS_Y;
            try {
                int rotation = windowManager.getDefaultDisplay().getRotation();
                if (rotation == android.view.Surface.ROTATION_90) {
                    axisX = SensorManager.AXIS_Y;
                    axisY = SensorManager.AXIS_MINUS_X;
                } else if (rotation == android.view.Surface.ROTATION_180) {
                    axisX = SensorManager.AXIS_MINUS_X;
                    axisY = SensorManager.AXIS_MINUS_Y;
                } else if (rotation == android.view.Surface.ROTATION_270) {
                    axisX = SensorManager.AXIS_MINUS_Y;
                    axisY = SensorManager.AXIS_X;
                }
            } catch (Exception ignored) {
                // Use portrait axes when display rotation cannot be read.
            }

            if (!SensorManager.remapCoordinateSystem(rotationMatrix, axisX, axisY, remappedMatrix)) {
                return;
            }
            SensorManager.getOrientation(remappedMatrix, orientation);

            // Android's display-relative roll and pitch provide independent
            // horizontal and vertical channels. The previous matrix-row approach
            // made horizontal movement almost invisible on some portrait devices.
            float roll = orientation[2];
            float pitch = orientation[1];

            if (!calibrated) {
                baseRoll = roll;
                basePitch = pitch;
                calibrated = true;
                return;
            }

            float deltaRoll = wrapAngle(roll - baseRoll);
            float deltaPitch = wrapAngle(pitch - basePitch);
            targetX = clamp(-deltaRoll / 0.48f, -1f, 1f);
            targetY = clamp(deltaPitch / 0.48f, -1f, 1f);
        }

        private float wrapAngle(float value) {
            return (float) Math.atan2(Math.sin(value), Math.cos(value));
        }

        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) {
            // No calibration UI is needed; rotation-vector updates drive the wallpaper.
        }

        private float clamp(float value, float min, float max) {
            return Math.max(min, Math.min(max, value));
        }

        private RectF visibleViewport(Canvas canvas) {
            DisplayMetrics metrics = new DisplayMetrics();
            Display display = windowManager != null ? windowManager.getDefaultDisplay() : null;
            if (display != null) {
                display.getRealMetrics(metrics);
            } else {
                metrics.setTo(getResources().getDisplayMetrics());
            }

            // The wallpaper surface may be wider than the physical screen because
            // launchers reserve space for horizontal home-screen scrolling.
            float viewportWidth = Math.min(canvas.getWidth(), metrics.widthPixels);
            float viewportHeight = Math.min(canvas.getHeight(), metrics.heightPixels);
            float extraX = Math.max(0f, canvas.getWidth() - viewportWidth);
            float extraY = Math.max(0f, canvas.getHeight() - viewportHeight);
            float left = extraX * xOffset;
            float top = extraY * yOffset;
            return new RectF(left, top, left + viewportWidth, top + viewportHeight);
        }

        private void drawFrame() {
            if (!visible) return;

            // Low-latency smoothing without direction-specific scaling.
            currentX += (targetX - currentX) * 0.58f;
            currentY += (targetY - currentY) * 0.58f;

            SurfaceHolder holder = getSurfaceHolder();
            Canvas canvas = null;
            try {
                canvas = holder.lockCanvas();
                if (canvas != null) {
                    canvas.drawColor(0xff10151c);
                    if (background != null && !background.isRecycled()) {
                        RectF viewport = visibleViewport(canvas);
                        float viewportWidth = viewport.width();
                        float viewportHeight = viewport.height();

                        // CONTAIN, not CENTER_CROP: keep the complete photo/object
                        // visible on the phone. The 0.90 factor makes the subject
                        // look a little farther away and leaves room for parallax.
                        float scale = Math.min(viewportWidth / background.getWidth(),
                                viewportHeight / background.getHeight()) * 0.90f;
                        float bitmapWidth = background.getWidth() * scale;
                        float bitmapHeight = background.getHeight() * scale;
                        float centerLeft = viewport.centerX() - bitmapWidth / 2f;
                        float centerTop = viewport.centerY() - bitmapHeight / 2f;

                        // Read live settings at render time so slider changes apply
                        // immediately, without restarting the wallpaper service.
                        float strength = getSharedPreferences("wall", MODE_PRIVATE)
                                .getInt("strength", 8) / 20f;
                        float travelX = viewportWidth * 0.018f * strength;
                        float travelY = viewportHeight * 0.018f * strength;
                        float dx = currentX * travelX;
                        float dy = currentY * travelY;

                        boolean layered = foreground != null && !foreground.isRecycled();
                        float backgroundFactor = layered ? 0.12f : 0.55f;
                        float left = centerLeft + dx * backgroundFactor;
                        float top = centerTop + dy * backgroundFactor;

                        canvas.drawBitmap(background, null,
                                new RectF(left, top, left + bitmapWidth, top + bitmapHeight),
                                backgroundPaint);

                        if (layered) {
                            float fgLeft = centerLeft + dx;
                            float fgTop = centerTop + dy;
                            canvas.drawBitmap(foreground, null,
                                    new RectF(fgLeft, fgTop,
                                            fgLeft + bitmapWidth, fgTop + bitmapHeight),
                                    foregroundPaint);
                        }
                    }
                }
            } catch (Exception ignored) {
                // Wallpaper rendering must not crash the system wallpaper process.
            } finally {
                if (canvas != null) {
                    try {
                        holder.unlockCanvasAndPost(canvas);
                    } catch (Exception ignored) { }
                }
            }

            handler.removeCallbacks(frame);
            if (visible) handler.postDelayed(frame, 33L);
        }
    }
}
