package com.stickbatteryglow;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;

/** Keeps the lights matched to the battery. All light work happens on one background thread. */
public class GlowService extends Service {
    static final String PREFS = "settings";
    static final String TEST_COLOURS = "test_colours", TEST_RAINBOW = "test_rainbow", TURN_OFF = "turn_off";
    // Low, middle and high: setting names and defaults.
    static final String[] COLOUR_KEYS = {"low", "mid", "high"}, LEVEL_KEYS = {"low_at", "mid_at", "high_at"};
    static final int[] COLOURS = {0xff0000, 0xff6e00, 0x00ff00}, LEVELS = {15, 50, 90};

    private static final int SWEEP_MS = 250, DRIVER_FRAME_MS = 120, SETTINGS_FRAME_MS = 500;
    private static final int DRIVER_STEP = 6, SETTINGS_STEP = 12; // degrees of hue per frame
    private static final int SWITCH_CHECK_MS = 3000, RETRY_MS = 5000, RAINBOW_TEST_MS = 10000;

    static volatile String status = "Off";

    private SharedPreferences prefs;
    private Leds leds;
    private HandlerThread thread;
    private Handler worker;

    // Used only on the worker thread, apart from the first battery reading.
    private int percent = -1, sweep = -1, hue;
    private boolean charging, screenOn = true, ready, lightsOn = true, stopping;
    private long rainbowTestUntil, nextSwitchCheck;

    private final Runnable tick = new Runnable() {
        @Override public void run() { tick(); }
    };

    private final BroadcastReceiver events = new BroadcastReceiver() {
        @Override public void onReceive(Context context, final Intent intent) {
            worker.post(new Runnable() {
                @Override public void run() { onEvent(intent); }
            });
        }
    };

    private final SharedPreferences.OnSharedPreferenceChangeListener changed =
            new SharedPreferences.OnSharedPreferenceChangeListener() {
        @Override public void onSharedPreferenceChanged(SharedPreferences p, String key) {
            // Leds saves its own values here too; only the user's choices matter.
            if (key != null && !key.startsWith("saved_")) worker.post(tick);
        }
    };

    static void start(Context context, String action) {
        context.startForegroundService(new Intent(context, GlowService.class).setAction(action));
    }

    @Override public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        leds = new Leds(prefs);
        thread = new HandlerThread("lights");
        thread.start();
        worker = new Handler(thread.getLooper());
        screenOn = getSystemService(PowerManager.class).isInteractive();
        showNotification();

        IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        registerReceiver(events, filter);
        prefs.registerOnSharedPreferenceChangeListener(changed);
        status = "Starting";
        worker.post(tick);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        showNotification(); // required after every startForegroundService call
        final String action = intent == null ? null : intent.getAction();
        worker.post(new Runnable() {
            @Override public void run() { onCommand(action); }
        });
        return START_STICKY;
    }

    private void onCommand(String action) {
        if (TURN_OFF.equals(action)) {
            stopping = true;
            worker.removeCallbacks(tick);
            leds.handBack();
            status = "Off";
            stopSelf();
            return;
        }
        if (stopping) { // turned back on before the old stop finished
            stopping = false;
            ready = false;
        }
        if (TEST_COLOURS.equals(action)) sweep = 100;
        if (TEST_RAINBOW.equals(action)) rainbowTestUntil = SystemClock.elapsedRealtime() + RAINBOW_TEST_MS;
        tick();
    }

    private void onEvent(Intent intent) {
        String action = intent.getAction();
        if (Intent.ACTION_SCREEN_OFF.equals(action)) {
            screenOn = false;
        } else if (Intent.ACTION_SCREEN_ON.equals(action)) {
            screenOn = true;
            leds.forget(); // the lights may have been reset during sleep
        } else {
            int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            if (level < 0 || scale <= 0) return;
            percent = Math.round(level * 100f / scale);
            charging = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1) == BatteryManager.BATTERY_STATUS_CHARGING;
        }
        tick();
    }

    /** Updates the lights once and, only if something is moving, books the next update. */
    private void tick() {
        worker.removeCallbacks(tick);
        if (stopping || !screenOn) return;
        if (!ready && !prepare()) {
            worker.postDelayed(tick, RETRY_MS);
            return;
        }
        int brightness = prefs.getInt("brightness", 50);
        long now = SystemClock.elapsedRealtime();

        if (sweep >= 0) {
            status = "Testing colours: " + sweep + "%";
            leds.steady(Math.max(0, colourFor(sweep)), brightness); // OFF is shown as black
            sweep -= 5;
            worker.postDelayed(tick, SWEEP_MS);
            return;
        }

        boolean testing = now < rainbowTestUntil;
        if (testing || (charging && prefs.getBoolean("rainbow", true))) {
            if (now >= nextSwitchCheck) {
                lightsOn = leds.switchedOn();
                nextSwitchCheck = now + SWITCH_CHECK_MS;
            }
            status = testing ? "Testing rainbow" : "Battery " + percent + "%, charging";
            if (!lightsOn) {
                status += " (lights are off in the system menu)";
                worker.postDelayed(tick, SWITCH_CHECK_MS);
                return;
            }
            boolean ok = leds.rainbow(Colours.hue(hue), Colours.hue(hue + 180), brightness);
            boolean fast = leds.hasDriver();
            hue = (hue + (fast ? DRIVER_STEP : SETTINGS_STEP)) % 360;
            if (!ok) status = "The system refused the light change";
            worker.postDelayed(tick, !ok ? RETRY_MS : fast ? DRIVER_FRAME_MS : SETTINGS_FRAME_MS);
            return;
        }

        if (percent < 0) return; // the first battery reading arrives by itself
        int colour = colourFor(percent);
        if (leds.steady(Math.max(0, colour), brightness)) {
            status = "Battery " + percent + "%" + (charging ? ", charging" : "") + (colour == Colours.OFF ? ", lights off" : "");
        } else {
            status = "The system refused the light change";
            worker.postDelayed(tick, RETRY_MS);
        }
    }

    private boolean prepare() {
        if (!Root.available()) {
            status = "Retroid's system service was not found";
            return false;
        }
        if (!leds.supported()) {
            status = "No stick light settings found";
            return false;
        }
        // Switch the lights on only when the user turns the app on, so the system menu still wins later.
        if (!prefs.contains("saved_switch")) leds.takeOver();
        ready = true;
        return true;
    }

    private int colourFor(int battery) {
        return Colours.forBattery(battery, read(prefs, COLOUR_KEYS, COLOURS), read(prefs, LEVEL_KEYS, LEVELS));
    }

    static int[] read(SharedPreferences prefs, String[] keys, int[] defaults) {
        int[] values = new int[keys.length];
        for (int i = 0; i < keys.length; i++) values[i] = prefs.getInt(keys[i], defaults[i]);
        return values;
    }

    private void showNotification() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("glow", "Running", NotificationManager.IMPORTANCE_MIN));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        startForeground(1, new Notification.Builder(this, "glow").setSmallIcon(R.drawable.ring)
                .setContentTitle("Stick lights follow the battery").setContentIntent(open).setOngoing(true).build());
    }

    @Override public void onDestroy() {
        unregisterReceiver(events);
        prefs.unregisterOnSharedPreferenceChangeListener(changed);
        thread.quitSafely();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
