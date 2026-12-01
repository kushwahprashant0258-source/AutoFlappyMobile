package com.autoflappy.mobile;

import android.app.*;
import android.content.Context;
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
import android.widget.Toast;
import java.nio.ByteBuffer;
import java.util.function.Consumer;

/** Reads the screen and runs the bot on every new frame. */
public class CaptureService extends Service {
    static final String SETUP = "setup", TOGGLE = "toggle", SHOW = "show", QUIT = "quit";
    static volatile CaptureService instance;

    private HandlerThread thread;
    private Handler worker;
    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaProjection projection;
    private VirtualDisplay display;
    private volatile ImageReader reader;
    private Image latest;                 // only touched on the worker thread
    private FlappyBrain brain;            // only touched on the worker thread
    private FlappyBrain.Config config;
    private Pilot pilot;                  // what Smart mode has learned about the current game
    private String pilotGame = "";
    private long lastTap, lastSeen;
    private volatile long lastFrame;
    private volatile boolean botOn;
    private int width, height;
    private int frameWidth, frameHeight;  // screen size, only touched on the worker thread after start
    private int shrink = 1;               // 2 = weak phone mode: capture at half width and height
    private boolean userQuit;
    private String stopReason = "Android closed it";

    /** Backup stop: if frames stop arriving, the frame handler can no longer stop the bot itself. */
    private final Runnable watchdog = new Runnable() {
        @Override public void run() {
            if (!botOn) return;
            if (SystemClock.uptimeMillis() - lastFrame > 4000) {
                botFailed("Stopped: the screen is not changing or cannot be read");
                return;
            }
            main.postDelayed(this, 1000);
        }
    };

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (action != null) {
            if (projection == null) stopSelf(); else command(action);
            return START_NOT_STICKY;
        }
        if (projection != null) {
            if (TapService.instance != null) TapService.instance.showPanel();
            return START_NOT_STICKY;
        }
        if (intent == null) { stopSelf(); return START_NOT_STICKY; }
        try {
            begin(intent);
        } catch (Exception e) {
            stopReason = "could not start (" + e.getClass().getSimpleName() + ": " + e.getMessage() + ")";
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void begin(Intent intent) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("run", "AutoFlappy controls",
                NotificationManager.IMPORTANCE_LOW));
        nm.cancel(2);
        // Backup controls: these work even if the floating buttons are hidden.
        Notification n = new Notification.Builder(this, "run")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("AutoFlappy controls")
                .setContentText("Expand for Start/Stop, Setup and Quit")
                .setOngoing(true)
                .addAction(action("Start/Stop", TOGGLE, 1))
                .addAction(action("Setup", SETUP, 2))
                .addAction(action("Quit", QUIT, 3))
                .setContentIntent(pending(SHOW, 4))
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
        if (projection == null) throw new IllegalStateException("permission was not given");
        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() {
                stopReason = "Android ended screen sharing (screen lock or another recorder can do this)";
                stopSelf();
            }
        }, main);

        DisplayMetrics dm = metrics();
        width = dm.widthPixels;
        height = dm.heightPixels;
        shrink = Settings.prefs(this).getBoolean("lowMemory", true) ? 2 : 1;
        frameWidth = width;
        frameHeight = height;
        reader = newReader(width / shrink, height / shrink);
        display = projection.createVirtualDisplay("flappy", width / shrink, height / shrink, dm.densityDpi / shrink,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, worker);
        instance = this;
        Report.add(this, "Screen reading started " + width + "x" + height + ", capture 1/" + shrink);
        if (TapService.instance != null) TapService.instance.showPanel();
    }

    private PendingIntent pending(String action, int id) {
        return PendingIntent.getService(this, id, new Intent(this, CaptureService.class).setAction(action),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification.Action action(String label, String action, int id) {
        return new Notification.Action.Builder(null, label, pending(action, id)).build();
    }

    private void command(String action) {
        if (QUIT.equals(action)) { quit(); return; }
        TapService t = TapService.instance;
        if (t == null) {
            Toast.makeText(this, "Accessibility is off. Turn AutoFlappy on again", Toast.LENGTH_LONG).show();
            return;
        }
        if (SETUP.equals(action)) t.startSetup();
        else if (TOGGLE.equals(action)) t.toggleBot();
        else t.resetPanel();
    }

    void quit() {
        userQuit = true;
        stopReason = "you closed it";
        stopSelf();
    }

    private DisplayMetrics metrics() {
        DisplayMetrics dm = new DisplayMetrics();
        getSystemService(WindowManager.class).getDefaultDisplay().getRealMetrics(dm);
        return dm;
    }

    private ImageReader newReader(int w, int h) {
        ImageReader r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3);
        r.setOnImageAvailableListener(this::onFrame, worker);
        return r;
    }

    private void onFrame(ImageReader r) {
        if (r != reader) return;              // left over from before a rotation
        try {
            Image img = r.acquireLatestImage();
            if (img == null) return;
            if (latest != null) latest.close();
            latest = img;
            lastFrame = SystemClock.uptimeMillis();
            think();
        } catch (Exception e) {
            Report.add(this, "Frame error: " + e);
            if (brain != null) botFailed("Stopped: could not read the screen. Copy the report in the app");
        }
    }

    private void think() {
        if (brain == null || latest == null) return;
        long now = SystemClock.uptimeMillis();
        boolean tap = brain.shouldTap(pixels(latest, frameWidth, frameHeight), now);
        if (brain.birdSeen) lastSeen = now;
        TapService t = TapService.instance;
        if (t == null || now - lastSeen > 3000) {
            botFailed("Stopped: bird not found for 3 seconds");
            return;
        }
        // Smart mode tracks its own taps, so it needs only a short safety gap.
        if (tap && now - lastTap >= (config.smart ? 40 : config.cooldownMs)) {
            lastTap = now;
            t.tap(config.tapX, config.tapY);
        }
    }

    /** Called on the worker thread. */
    private void botFailed(String why) {
        if (Looper.myLooper() != worker.getLooper()) { worker.post(() -> botFailed(why)); return; }
        brain = null;
        botOn = false;
        Report.add(this, why);
        if (TapService.instance != null) TapService.instance.onBotStopped(why);
    }

    /** Reads the captured image using full screen positions, whatever size it was captured at. */
    private static FlappyBrain.Pixels pixels(Image img, int w, int h) {
        Image.Plane plane = img.getPlanes()[0];
        ByteBuffer b = plane.getBuffer();
        int row = plane.getRowStride(), step = plane.getPixelStride();
        int iw = img.getWidth(), ih = img.getHeight();
        return new FlappyBrain.Pixels() {
            public int rgb(int x, int y) {
                int i = (int) ((long) y * ih / h) * row + (int) ((long) x * iw / w) * step;
                return ((b.get(i) & 255) << 16) | ((b.get(i + 1) & 255) << 8) | (b.get(i + 2) & 255);
            }
            public int width() { return w; }
            public int height() { return h; }
        };
    }

    void startBot() {
        FlappyBrain.Config c = Settings.load(this);
        botOn = true;
        lastFrame = SystemClock.uptimeMillis();
        main.removeCallbacks(watchdog);
        main.postDelayed(watchdog, 1000);
        worker.post(() -> {
            config = c;
            String game = c.birdX + "," + c.right + "," + c.bottom + "," + c.pipeColor + "," + c.lookaheadMs;
            if (pilot == null || !game.equals(pilotGame)) pilot = new Pilot(c.lookaheadMs);
            pilotGame = game;
            brain = new FlappyBrain(c, c.smart ? pilot : null);
            lastSeen = SystemClock.uptimeMillis() + 2000; // grace period before the first sighting
            try {
                think();  // a still start screen sends no new frames, so use the current one
            } catch (Exception e) {
                botFailed("Stopped: " + e.getClass().getSimpleName() + ". Run SETUP again");
            }
        });
    }

    void stopBot() {
        botOn = false;
        main.removeCallbacks(watchdog);
        if (worker != null) worker.post(() -> brain = null);
    }

    /** Copies the current screen into a bitmap, or gives null if that is not possible. */
    void snapshot(Consumer<Bitmap> result) {
        worker.post(() -> {
            Bitmap shot = null;
            try {
                if (latest != null) {
                    FlappyBrain.Pixels p = pixels(latest, frameWidth, frameHeight);
                    int w = p.width(), h = p.height();
                    int[] data = new int[w * h];
                    for (int y = 0; y < h; y++) {
                        for (int x = 0; x < w; x++) data[y * w + x] = 0xFF000000 | p.rgb(x, y);
                    }
                    shot = Bitmap.createBitmap(data, w, h, Bitmap.Config.ARGB_8888);
                }
            } catch (Exception | OutOfMemoryError e) {
                Report.add(this, "Screenshot failed: " + e);
            }
            Bitmap done = shot;
            main.post(() -> result.accept(done));
        });
    }

    /** Games often rotate the screen, so the capture is resized to match instead of closing. */
    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (display == null) return;
        DisplayMetrics dm = metrics();
        if (dm.widthPixels == width && dm.heightPixels == height) return;
        width = dm.widthPixels;
        height = dm.heightPixels;
        Report.add(this, "Screen changed to " + width + "x" + height);
        if (TapService.instance != null) TapService.instance.onRotated();
        worker.post(() -> {
            try {
                brain = null;
                if (latest != null) latest.close();
                latest = null;
                ImageReader old = reader;
                frameWidth = dm.widthPixels;
                frameHeight = dm.heightPixels;
                reader = newReader(frameWidth / shrink, frameHeight / shrink);
                display.resize(frameWidth / shrink, frameHeight / shrink, dm.densityDpi / shrink);
                display.setSurface(reader.getSurface());
                old.close();
            } catch (Exception e) {
                stopReason = "rotation failed (" + e + ")";
                stopSelf();
            }
        });
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level == TRIM_MEMORY_RUNNING_CRITICAL) Report.add(this, "Phone is very low on memory");
    }

    @Override public void onTaskRemoved(Intent i) { Report.add(this, "App removed from recent apps"); }

    @Override public void onDestroy() {
        instance = null;
        botOn = false;
        main.removeCallbacks(watchdog);
        Report.add(this, "Screen reading stopped: " + stopReason);
        if (TapService.instance != null) TapService.instance.onCaptureLost(userQuit);
        if (!userQuit) tellUser();
        if (worker != null) {
            worker.post(() -> {
                brain = null;
                if (display != null) display.release();
                display = null;
                if (latest != null) latest.close();
                latest = null;
                if (reader != null) reader.close();
                thread.quitSafely();
            });
        }
        if (projection != null) projection.stop();
        super.onDestroy();
    }

    private void tellUser() {
        PendingIntent open = PendingIntent.getActivity(this, 5, restartIntent(this),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        getSystemService(NotificationManager.class).notify(2, new Notification.Builder(this, "run")
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle("AutoFlappy screen reading stopped")
                .setContentText("Tap to restart. Reason: " + stopReason)
                .setStyle(new Notification.BigTextStyle().bigText("Tap to restart. Reason: " + stopReason))
                .setContentIntent(open).setAutoCancel(true).build());
        Toast.makeText(this, "Screen reading stopped: " + stopReason, Toast.LENGTH_LONG).show();
    }

    static Intent restartIntent(Context c) {
        return new Intent(c, MainActivity.class).putExtra("capture", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    }
}
