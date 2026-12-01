package com.autoflappy.mobile;

import android.app.*;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.*;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import java.nio.ByteBuffer;
import java.util.function.Consumer;

/** Reads the screen and runs the bot on every new frame. */
public class CaptureService extends Service {
    static volatile CaptureService instance;

    private HandlerThread thread;
    private Handler worker;
    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private Image latest;                 // only touched on the worker thread
    private FlappyBrain brain;            // only touched on the worker thread
    private FlappyBrain.Config config;
    private long lastTap, lastSeen;
    private int orientation;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || projection != null) return START_NOT_STICKY;
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("run", "AutoFlappy", NotificationManager.IMPORTANCE_LOW));
        Notification n = new Notification.Builder(this, "run")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("AutoFlappy is reading the screen")
                .setContentText("Use the floating X button to close it")
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(1, n);
        }

        thread = new HandlerThread("capture", android.os.Process.THREAD_PRIORITY_DISPLAY);
        thread.start();
        worker = new Handler(thread.getLooper());

        MediaProjectionManager m = getSystemService(MediaProjectionManager.class);
        projection = m.getMediaProjection(intent.getIntExtra("code", 0), intent.getParcelableExtra("data"));
        if (projection == null) { stopSelf(); return START_NOT_STICKY; }
        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() { stopSelf(); }
        }, main);

        DisplayMetrics dm = new DisplayMetrics();
        getSystemService(WindowManager.class).getDefaultDisplay().getRealMetrics(dm);
        orientation = getResources().getConfiguration().orientation;
        reader = ImageReader.newInstance(dm.widthPixels, dm.heightPixels, PixelFormat.RGBA_8888, 3);
        reader.setOnImageAvailableListener(this::onFrame, worker);
        display = projection.createVirtualDisplay("flappy", dm.widthPixels, dm.heightPixels, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, worker);
        instance = this;
        if (TapService.instance != null) TapService.instance.showPanel();
        return START_NOT_STICKY;
    }

    private void onFrame(ImageReader r) {
        if (r != reader) return;              // left over from before a rotation
        Image img = r.acquireLatestImage();
        if (img == null) return;
        if (latest != null) latest.close();
        latest = img;
        if (brain == null) return;

        long now = SystemClock.uptimeMillis();
        boolean tap = brain.shouldTap(pixels(img), now);
        if (brain.birdSeen) lastSeen = now;
        TapService t = TapService.instance;
        if (t == null || now - lastSeen > 3000) {
            brain = null;
            if (t != null) t.onBotStopped("Stopped: bird not found for 3 seconds");
            return;
        }
        if (tap && now - lastTap >= config.cooldownMs) {
            lastTap = now;
            t.tap(config.tapX, config.tapY);
        }
    }

    private static FlappyBrain.Pixels pixels(Image img) {
        Image.Plane plane = img.getPlanes()[0];
        ByteBuffer b = plane.getBuffer();
        int row = plane.getRowStride(), step = plane.getPixelStride();
        int w = img.getWidth(), h = img.getHeight();
        return new FlappyBrain.Pixels() {
            public int rgb(int x, int y) {
                int i = y * row + x * step;
                return ((b.get(i) & 255) << 16) | ((b.get(i + 1) & 255) << 8) | (b.get(i + 2) & 255);
            }
            public int width() { return w; }
            public int height() { return h; }
        };
    }

    void startBot() {
        FlappyBrain.Config c = Settings.load(this);
        worker.post(() -> {
            config = c;
            brain = new FlappyBrain(c);
            lastSeen = SystemClock.uptimeMillis() + 2000; // grace period before the first sighting
        });
    }

    void stopBot() { if (worker != null) worker.post(() -> brain = null); }

    /** Copies the current screen into a bitmap, or gives null if there is no frame yet. */
    void snapshot(Consumer<Bitmap> result) {
        worker.post(() -> {
            Bitmap shot = null;
            if (latest != null) {
                FlappyBrain.Pixels p = pixels(latest);
                int w = p.width(), h = p.height();
                int[] data = new int[w * h];
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) data[y * w + x] = 0xFF000000 | p.rgb(x, y);
                }
                shot = Bitmap.createBitmap(data, w, h, Bitmap.Config.ARGB_8888);
            }
            Bitmap done = shot;
            main.post(() -> result.accept(done));
        });
    }

    /** Games often rotate the screen, so the capture is resized to match instead of closing. */
    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (c.orientation == orientation || worker == null) return;
        orientation = c.orientation;
        if (TapService.instance != null) TapService.instance.onRotated();
        DisplayMetrics dm = new DisplayMetrics();
        getSystemService(WindowManager.class).getDefaultDisplay().getRealMetrics(dm);
        worker.post(() -> {
            if (display == null) return;
            brain = null;
            ImageReader old = reader;
            reader = ImageReader.newInstance(dm.widthPixels, dm.heightPixels, PixelFormat.RGBA_8888, 3);
            reader.setOnImageAvailableListener(this::onFrame, worker);
            display.resize(dm.widthPixels, dm.heightPixels, dm.densityDpi);
            display.setSurface(reader.getSurface());
            if (latest != null) latest.close();
            latest = null;
            old.close();
        });
    }

    @Override public void onDestroy() {
        instance = null;
        if (TapService.instance != null) TapService.instance.hidePanel();
        if (worker != null) {
            worker.post(() -> {
                brain = null;
                if (display != null) display.release();
                if (latest != null) latest.close();
                latest = null;
                if (reader != null) reader.close();
                thread.quitSafely();
            });
        }
        if (projection != null) projection.stop();
        super.onDestroy();
    }
}
