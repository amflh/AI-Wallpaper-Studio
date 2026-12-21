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

import java.io.IOException;
import java.io.InputStream;
import java.io.File;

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
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private Bitmap wallpaper;
        private boolean visible;
        private boolean calibrated;
        private float baseRoll;
        private float basePitch;
        private float targetX;
        private float targetY;
        private float currentX;
        private float currentY;

        private final Runnable frame = new Runnable() {
            @Override public void run() {
                drawFrame();
            }
        };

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
                sensors.unregisterListener(this);
                handler.removeCallbacks(frame);
            }
        }

        private void loadWallpaper() {
            File file = new File(getFilesDir(), "wall.jpg");
            Bitmap newBitmap = BitmapFactory.decodeFile(file.getAbsolutePath());
            if (newBitmap != null) {
                if (wallpaper != null && !wallpaper.isRecycled()) wallpaper.recycle();
                wallpaper = newBitmap;
            }
        }

        private void registerMotionSensor() {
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
            sensors.unregisterListener(this);
            handler.removeCallbacks(frame);
            super.onSurfaceDestroyed(holder);
        }

        @Override
        public void onDestroy() {
            visible = false;
            sensors.unregisterListener(this);
            handler.removeCallbacks(frame);
            if (wallpaper != null && !wallpaper.isRecycled()) wallpaper.recycle();
            wallpaper = null;
            super.onDestroy();
        }

        @Override
        public void onSensorChanged(SensorEvent event) {
            if (event == null || event.values == null) return;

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
                // Keep the natural portrait coordinate system.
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

            // Limit the response to a small fraction of the available image overscan.
            targetX = clamp(-deltaRoll / 0.70f, -1f, 1f) * strength * 0.35f;
            targetY = clamp(deltaPitch / 0.70f, -1f, 1f) * strength * 0.35f;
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

            // A quicker response keeps the movement visually in step with the phone.
            currentX += (targetX - currentX) * 0.34f;
            currentY += (targetY - currentY) * 0.34f;

            SurfaceHolder holder = getSurfaceHolder();
            Canvas canvas = null;
            try {
                canvas = holder.lockCanvas();
                if (canvas != null) {
                    canvas.drawColor(0xff10151c);
                    if (wallpaper != null && !wallpaper.isRecycled()) {
                        float width = canvas.getWidth();
                        float height = canvas.getHeight();
                        float scale = Math.max(width / wallpaper.getWidth(),
                                height / wallpaper.getHeight()) * 1.10f;
                        float bitmapWidth = wallpaper.getWidth() * scale;
                        float bitmapHeight = wallpaper.getHeight() * scale;
                        float overflowX = Math.max(0f, bitmapWidth - width);
                        float overflowY = Math.max(0f, bitmapHeight - height);
                        float left = (width - bitmapWidth) / 2f + currentX * overflowX / 2f;
                        float top = (height - bitmapHeight) / 2f + currentY * overflowY / 2f;
                        canvas.drawBitmap(wallpaper, null,
                                new RectF(left, top, left + bitmapWidth, top + bitmapHeight), paint);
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
