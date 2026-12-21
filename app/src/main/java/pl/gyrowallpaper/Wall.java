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
                WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
                int rotation = wm.getDefaultDisplay().getRotation();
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
            float strength = getSharedPreferences("wall", MODE_PRIVATE)
                    .getInt("strength", 8) / 20f;

            // Gentle travel with a smaller background shift and a stronger subject shift.
            targetX = clamp(-deltaRoll / 0.55f, -1f, 1f) * strength * 0.45f;
            targetY = clamp(deltaPitch / 0.55f, -1f, 1f) * strength * 0.45f;
        }

        private float wrapAngle(float value) {
            return (float) Math.atan2(Math.sin(value), Math.cos(value));
        }

        private float clamp(float value, float min, float max) {
            return Math.max(min, Math.min(max, value));
        }

        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) { }

        private void drawFrame() {
            if (!visible) return;

            // Fast damping reduces visible lag without making the movement twitchy.
            currentX += (targetX - currentX) * 0.72f;
            currentY += (targetY - currentY) * 0.72f;

            SurfaceHolder holder = getSurfaceHolder();
            Canvas canvas = null;
            try {
                canvas = holder.lockCanvas();
                if (canvas != null) {
                    canvas.drawColor(0xff10151c);
                    if (background != null && !background.isRecycled()) {
                        float width = canvas.getWidth();
                        float height = canvas.getHeight();
                        float scale = Math.max(width / background.getWidth(),
                                height / background.getHeight()) * 1.15f;
                        float bitmapWidth = background.getWidth() * scale;
                        float bitmapHeight = background.getHeight() * scale;
                        float overflowX = Math.max(0f, bitmapWidth - width);
                        float overflowY = Math.max(0f, bitmapHeight - height);
                        float centerLeft = (width - bitmapWidth) / 2f;
                        float centerTop = (height - bitmapHeight) / 2f;

                        if (foreground != null && !foreground.isRecycled()) {
                            float backgroundLeft = centerLeft + currentX * overflowX * 0.16f;
                            float backgroundTop = centerTop + currentY * overflowY * 0.16f;
                            canvas.drawBitmap(background, null,
                                    new RectF(backgroundLeft, backgroundTop,
                                            backgroundLeft + bitmapWidth,
                                            backgroundTop + bitmapHeight),
                                    backgroundPaint);

                            float foregroundLeft = centerLeft + currentX * overflowX * 1.20f;
                            float foregroundTop = centerTop + currentY * overflowY * 1.20f;
                            canvas.drawBitmap(foreground, null,
                                    new RectF(foregroundLeft, foregroundTop,
                                            foregroundLeft + bitmapWidth,
                                            foregroundTop + bitmapHeight),
                                    foregroundPaint);
                        } else {
                            float left = centerLeft + currentX * overflowX * 0.50f;
                            float top = centerTop + currentY * overflowY * 0.50f;
                            canvas.drawBitmap(background, null,
                                    new RectF(left, top, left + bitmapWidth, top + bitmapHeight),
                                    backgroundPaint);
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
