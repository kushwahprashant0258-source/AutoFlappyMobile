package com.autoflappy.mobile;

import android.app.*;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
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
import java.util.function.IntConsumer;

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
        Image img = r.acquireLatestImage();
        if (img == null) return;
        if (latest != null) latest.close();
        latest = img;
        if (brain == null) return;

        long now = SystemClock.uptimeMillis();
        boolean tap = brain.shouldTap(pixels(img));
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

    /** Reads a colour. If darkest is true, picks the darkest pixel near the point (bird outline). */
    void readColor(int x, int y, boolean darkest, IntConsumer result) {
        worker.post(() -> {
            int color = -1;
            if (latest != null) {
                FlappyBrain.Pixels p = pixels(latest);
                if (x >= 0 && y >= 0 && x < p.width() && y < p.height()) color = p.rgb(x, y);
                if (darkest && color >= 0) {
                    // Search straight up and down, because the bot scans that exact column.
                    int best = Integer.MAX_VALUE;
                    for (int j = Math.max(0, y - 40); j < Math.min(p.height(), y + 40); j++) {
                        int c = p.rgb(x, j);
                        int light = ((c >> 16) & 255) + ((c >> 8) & 255) + (c & 255);
                        if (light < best) { best = light; color = c; }
                    }
                }
            }
            int found = color;
            main.post(() -> result.accept(found));
        });
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (c.orientation != orientation) stopSelf(); // capture size no longer matches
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
