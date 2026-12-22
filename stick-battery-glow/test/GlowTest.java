package com.stickbatteryglow;

import static org.junit.Assert.*;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.BatteryManager;
import android.os.Binder;
import android.os.Looper;
import android.os.Parcel;
import android.view.View;
import android.view.ViewGroup;
import android.widget.SeekBar;
import java.io.FileOutputStream;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowLooper;

/** Runs the real app code on a simulated Android 13, with a stand-in for Retroid's system service. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, qualifiers = "w640dp-h480dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class GlowTest {
    static final String COLOUR = "joystick_led_light_picker_color", SWITCH = "joystick_light_enabled";

    /** Behaves like PServerBinder: keeps settings and records commands. */
    static class FakeRetroid extends Binder {
        final Map<String, String> settings = new HashMap<>();
        final List<String> commands = new ArrayList<>();
        boolean driver;

        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            assertEquals(0, code);
            String[] args = data.createStringArray();
            assertEquals("1", args[1]);
            commands.add(args[0]);
            String out = null, c = args[0];
            if (c.startsWith("settings get system ")) out = settings.get(c.substring(20));
            else if (c.startsWith("settings put system ")) {
                String[] p = c.substring(20).split(" ", 2);
                assertTrue("value must be quoted: " + c, p[1].matches("'[^']*'"));
                settings.put(p[0], p[1].substring(1, p[1].length() - 1));
            } else if (c.startsWith("ls /sys/class/sn3112l/led/brightness") && driver) out = "/sys/class/sn3112l/led/brightness";
            reply.writeByteArray(out == null ? null : out.getBytes());
            return true;
        }
    }

    final FakeRetroid device = new FakeRetroid();
    final Context app = RuntimeEnvironment.getApplication();
    final SharedPreferences prefs = app.getSharedPreferences(GlowService.PREFS, 0);
    ServiceController<GlowService> service;

    @Before public void setUp() {
        Root.testBinder = device;
        device.settings.put(SWITCH, "0,0"); // as found on a real Nova: lights off and no colour chosen yet
    }

    void battery(int percent, int status) {
        app.sendStickyBroadcast(new Intent(Intent.ACTION_BATTERY_CHANGED).putExtra(BatteryManager.EXTRA_LEVEL, percent)
                .putExtra(BatteryManager.EXTRA_SCALE, 100).putExtra(BatteryManager.EXTRA_STATUS, status));
        settle(0);
    }

    void start() {
        service = Robolectric.buildService(GlowService.class, new Intent()).create().startCommand(0, 1);
        settle(0);
    }

    void send(String action) {
        service.get().onStartCommand(new Intent(action), 0, 2);
        settle(0);
    }

    /** Lets both threads catch up, moving the clock forward. */
    void settle(int ms) {
        for (int t = 0; t <= ms; t += 50) {
            for (int i = 0; i < 3; i++) {
                for (Looper l : ShadowLooper.getAllLoopers()) Shadows.shadowOf(l).idle();
            }
            if (t < ms) org.robolectric.shadows.ShadowSystemClock.advanceBy(50, TimeUnit.MILLISECONDS);
        }
    }

    long count(String part) {
        return device.commands.stream().filter(c -> c.contains(part)).count();
    }

    @Test public void colours() {
        int[] c = GlowService.COLOURS, normal = GlowService.LEVELS, custom = {30, 40, 60};
        assertEquals(0xff0000, Colours.forBattery(15, c, normal));
        assertEquals(0xff6e00, Colours.forBattery(50, c, normal));
        assertEquals(0x00ff00, Colours.forBattery(90, c, normal));
        assertEquals(0x80b700, Colours.forBattery(70, c, normal));
        assertEquals(0xff0000, Colours.forBattery(30, c, custom));
        assertEquals(0xff3700, Colours.forBattery(35, c, custom));
        assertEquals(0xff6e00, Colours.forBattery(40, c, custom));
        assertEquals(0x00ff00, Colours.forBattery(60, c, custom));
        assertEquals(0x00ff00, Colours.forBattery(100, c, new int[] {90, 95, 100}));
        assertEquals(0xff0000, Colours.forBattery(0, c, new int[] {5, 10, 15}));
        int off = Colours.OFF;
        int[] redOnly = {0xff0000, off, off};
        assertEquals(0xff0000, Colours.forBattery(0, redOnly, normal));
        assertEquals(0xff0000, Colours.forBattery(15, redOnly, normal));
        for (int p = 16; p <= 100; p++) assertEquals("at " + p, off, Colours.forBattery(p, redOnly, normal));
        int[] noHigh = {0xff0000, 0xff6e00, off};
        assertEquals(0xff3700, Colours.forBattery(35, noHigh, new int[] {30, 40, 60}));
        assertEquals(0xff6e00, Colours.forBattery(89, noHigh, normal));
        assertEquals(off, Colours.forBattery(90, noHigh, normal));
        int[] highOnly = {off, off, 0x00ff00};
        assertEquals(off, Colours.forBattery(89, highOnly, normal));
        assertEquals(0x00ff00, Colours.forBattery(90, highOnly, normal));
        assertEquals(0x800000, Colours.dim(0xff0000, 50));
        assertEquals(0xff0000, Colours.hue(0));
        assertEquals(0x00ff00, Colours.hue(120));
        assertEquals(0x0000ff, Colours.hue(-120));
    }

    @Test public void steadyColourFollowsBattery() {
        battery(100, BatteryManager.BATTERY_STATUS_DISCHARGING);
        start();
        assertEquals("1,1", device.settings.get(SWITCH));
        assertEquals("#ff00ff00,#ff00ff00", device.settings.get(COLOUR));
        assertEquals("0.50", device.settings.get("led_light_brightness_percent"));
        battery(10, BatteryManager.BATTERY_STATUS_DISCHARGING);
        assertEquals("#ffff0000,#ffff0000", device.settings.get(COLOUR));
        assertEquals("Battery 10%", GlowService.status);
    }

    @Test public void changingLevelsUpdatesTheLightsAtOnce() {
        battery(60, BatteryManager.BATTERY_STATUS_DISCHARGING);
        start();
        assertNotEquals("#ff00ff00,#ff00ff00", device.settings.get(COLOUR));
        prefs.edit().putInt("high_at", 60).commit();
        settle(0);
        assertEquals("#ff00ff00,#ff00ff00", device.settings.get(COLOUR));
    }

    static void bars(View v, List<SeekBar> out) {
        if (v instanceof SeekBar) out.add((SeekBar) v);
        else if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) bars(((ViewGroup) v).getChildAt(i), out);
    }

    @Test public void levelSlidersSaveAndCannotCross() {
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        List<SeekBar> bars = new ArrayList<>(); // brightness, high, middle, low
        bars(activity.getWindow().getDecorView(), bars);
        assertEquals(4, bars.size());
        bars.get(3).setProgress(6);
        assertEquals(30, prefs.getInt("low_at", 0));
        bars.get(3).setProgress(20);
        assertEquals("stops below the middle", 45, prefs.getInt("low_at", 0));
        assertEquals(9, bars.get(3).getProgress());
        bars.get(1).setProgress(1);
        assertEquals("stops above the middle", 55, prefs.getInt("high_at", 0));
        bars.get(2).setProgress(1);
        assertEquals("no room to move", 50, prefs.getInt("mid_at", 50));
        assertEquals(10, bars.get(2).getProgress());
    }

    @Test public void redOnlyWhenLow() {
        prefs.edit().putInt("mid", Colours.OFF).putInt("high", Colours.OFF).putBoolean("rainbow", false).commit();
        battery(80, BatteryManager.BATTERY_STATUS_DISCHARGING);
        start();
        assertEquals("#ff000000,#ff000000", device.settings.get(COLOUR));
        assertEquals("Battery 80%, lights off", GlowService.status);
        battery(16, BatteryManager.BATTERY_STATUS_DISCHARGING);
        assertEquals("#ff000000,#ff000000", device.settings.get(COLOUR));
        battery(15, BatteryManager.BATTERY_STATUS_DISCHARGING);
        assertEquals("#ffff0000,#ffff0000", device.settings.get(COLOUR));
        battery(16, BatteryManager.BATTERY_STATUS_CHARGING);
        assertEquals("#ff000000,#ff000000", device.settings.get(COLOUR));
    }

    @Test public void idleSendsNothing() {
        battery(60, BatteryManager.BATTERY_STATUS_DISCHARGING);
        start();
        int before = device.commands.size();
        settle(60000);
        battery(60, BatteryManager.BATTERY_STATUS_DISCHARGING);
        assertEquals(before, device.commands.size());
    }

    @Test public void rainbowThroughDriverThenBack() {
        device.driver = true;
        battery(60, BatteryManager.BATTERY_STATUS_CHARGING);
        start();
        settle(2000);
        assertTrue(count("/sys/class/sn3112l") > 10);
        assertTrue(device.commands.contains(
                "echo 1-128:0:0:255 > /sys/class/sn3112l/led/brightness; echo 1-0:128:128:255 > /sys/class/sn3112r/led/brightness"));
        battery(100, BatteryManager.BATTERY_STATUS_FULL);
        assertEquals("#ff00ff00,#ff00ff00", device.settings.get(COLOUR));
        assertTrue("nudged so the firmware reapplies it", device.commands.contains(
                "settings put system " + COLOUR + " '#ff01fe01,#ff01fe01'"));
        int before = device.commands.size();
        settle(5000);
        assertEquals(before, device.commands.size());
    }

    @Test public void rainbowThroughSettings() {
        battery(60, BatteryManager.BATTERY_STATUS_CHARGING);
        start();
        settle(3000);
        long changes = count("put system " + COLOUR);
        assertTrue("" + changes, changes >= 5 && changes <= 8);
        assertEquals(0, count("echo"));
    }

    @Test public void rainbowCanBeTurnedOff() {
        battery(60, BatteryManager.BATTERY_STATUS_CHARGING);
        prefs.edit().putBoolean("rainbow", false).commit();
        start();
        int before = device.commands.size();
        settle(3000);
        assertEquals(before, device.commands.size());
    }

    @Test public void systemMenuCanTurnLightsOff() {
        device.driver = true;
        battery(60, BatteryManager.BATTERY_STATUS_CHARGING);
        start();
        device.settings.put(SWITCH, "0,0");
        settle(4000);
        long before = count("echo");
        settle(6000);
        assertEquals(before, count("echo"));
        assertEquals("0,0", device.settings.get(SWITCH));
    }

    @Test public void screenOffStopsTheRainbow() {
        battery(60, BatteryManager.BATTERY_STATUS_CHARGING);
        start();
        app.sendBroadcast(new Intent(Intent.ACTION_SCREEN_OFF));
        settle(0);
        int before = device.commands.size();
        settle(5000);
        assertEquals(before, device.commands.size());
        app.sendBroadcast(new Intent(Intent.ACTION_SCREEN_ON));
        settle(1000);
        assertTrue(device.commands.size() > before);
    }

    @Test public void turningOffRestoresTheUsersLights() {
        device.settings.put(SWITCH, "1,0");
        device.settings.put(COLOUR, "#ff112233,#ff445566");
        device.settings.put("led_light_brightness_percent", "0.8");
        battery(60, BatteryManager.BATTERY_STATUS_DISCHARGING);
        start();
        send(GlowService.TURN_OFF);
        assertEquals("1,0", device.settings.get(SWITCH));
        assertEquals("#ff112233,#ff445566", device.settings.get(COLOUR));
        assertEquals("0.8", device.settings.get("led_light_brightness_percent"));
        assertTrue(Shadows.shadowOf((Service) service.get()).isStoppedBySelf());
    }

    @Test public void colourTestSweepsThenReturns() {
        battery(60, BatteryManager.BATTERY_STATUS_CHARGING);
        prefs.edit().putBoolean("rainbow", false).commit();
        start();
        String normal = device.settings.get(COLOUR);
        send(GlowService.TEST_COLOURS);
        assertEquals("#ff00ff00,#ff00ff00", device.settings.get(COLOUR));
        settle(5100);
        assertEquals("#ffff0000,#ffff0000", device.settings.get(COLOUR));
        settle(1000);
        assertEquals(normal, device.settings.get(COLOUR));
    }

    @Test public void unsupportedDeviceIsReported() {
        device.settings.clear();
        battery(60, BatteryManager.BATTERY_STATUS_DISCHARGING);
        start();
        assertEquals("No stick light settings found", GlowService.status);
        assertEquals(0, count("put"));
        Root.testBinder = null;
        settle(6000);
        assertEquals("Retroid's system service was not found", GlowService.status);
    }

    @Test public void bootStartsOnlyWhenOn() {
        new BootReceiver().onReceive(app, new Intent(Intent.ACTION_BOOT_COMPLETED));
        assertNull(Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService());
        prefs.edit().putBoolean("on", true).commit();
        new BootReceiver().onReceive(app, new Intent(Intent.ACTION_BOOT_COMPLETED));
        assertNotNull(Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService());
    }

    @Test public void screenOpensAndDraws() throws Exception {
        GlowService.status = "Battery 72%";
        prefs.edit().putBoolean("on", true).commit();
        if (System.getProperty("redonly") != null) prefs.edit().putInt("mid", Colours.OFF).putInt("high", Colours.OFF).commit();
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        settle(100);
        View view = activity.getWindow().getDecorView();
        Bitmap image = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(image));
        String path = System.getProperty("screenshot");
        if (path != null) try (FileOutputStream out = new FileOutputStream(path)) { image.compress(Bitmap.CompressFormat.PNG, 100, out); }
        assertNotNull(Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService());
    }
}
