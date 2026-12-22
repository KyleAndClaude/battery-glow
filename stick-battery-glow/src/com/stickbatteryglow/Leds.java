package com.stickbatteryglow;

import android.content.SharedPreferences;
import java.util.Locale;

/**
 * The stick lights. Steady colours go through Retroid's own light settings, which the firmware applies.
 * The rainbow writes to the LED driver directly where it exists, because settings are slow to change.
 */
final class Leds {
    private static final String COLOUR = "joystick_led_light_picker_color"; // '#AARRGGBB,#AARRGGBB' (left, right)
    private static final String SWITCH = "joystick_light_enabled";          // '1,1'
    private static final String BRIGHTNESS = "led_light_brightness_percent"; // 0.0 to 1.0
    private static final String DRIVER = "/sys/class/sn3112%s/led/brightness"; // l or r

    private final SharedPreferences prefs;
    private Boolean driver;
    private String lastColour;
    private int lastBrightness = -1;
    private boolean driverUsed;

    Leds(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    /** True if the firmware has stick light settings. A new device may have only the switch. */
    boolean supported() {
        return !get(SWITCH).isEmpty() || !get(COLOUR).isEmpty();
    }

    /** Remembers the user's own light settings, then switches the lights on. */
    void takeOver() {
        if (!prefs.contains("saved_switch")) {
            prefs.edit().putString("saved_colour", get(COLOUR)).putString("saved_brightness", get(BRIGHTNESS))
                    .putString("saved_switch", get(SWITCH)).commit();
        }
        put(SWITCH, "1,1");
        forget();
    }

    /** Puts the user's own light settings back. */
    void handBack() {
        if (!prefs.contains("saved_switch")) return;
        String colour = prefs.getString("saved_colour", "");
        String brightness = prefs.getString("saved_brightness", "");
        String lightSwitch = prefs.getString("saved_switch", "");
        if (!brightness.isEmpty()) put(BRIGHTNESS, brightness);
        if (!colour.isEmpty()) put(COLOUR, colour);
        if (!lightSwitch.isEmpty()) put(SWITCH, lightSwitch);
        if (driverUsed && lightSwitch.equals("0,0")) writeDriver(0, 0);
        prefs.edit().remove("saved_colour").remove("saved_brightness").remove("saved_switch").commit();
        forget();
    }

    /** False when the user has turned the lights off in the system menu. */
    boolean switchedOn() {
        return get(SWITCH).contains("1");
    }

    /** Resend everything next time, even if it looks unchanged. */
    void forget() {
        lastColour = null;
        lastBrightness = -1;
    }

    /** Shows one steady colour on both sticks. Returns false if the firmware refused. */
    boolean steady(int colour, int brightness) {
        return settings(colour, colour, brightness, driverUsed || lastColour == null);
    }

    boolean hasDriver() {
        if (driver == null) {
            String found = Root.run("ls " + String.format(DRIVER, "l") + " 2>/dev/null");
            if (found == null) return false;
            driver = found.startsWith("/sys/");
        }
        return driver;
    }

    /** One step of the rainbow, with a different colour on each stick. */
    boolean rainbow(int left, int right, int brightness) {
        if (!hasDriver()) return settings(left, right, brightness, false);
        driverUsed = true;
        return writeDriver(Colours.dim(left, brightness), Colours.dim(right, brightness));
    }

    private boolean writeDriver(int left, int right) {
        return Root.run(driverCommand("l", left) + "; " + driverCommand("r", right)) != null;
    }

    static String driverCommand(String side, int c) {
        return "echo 1-" + (c >> 16 & 255) + ":" + (c >> 8 & 255) + ":" + (c & 255) + ":255 > " + String.format(DRIVER, side);
    }

    private boolean settings(int left, int right, int brightness, boolean force) {
        boolean ok = true;
        if (brightness != lastBrightness) {
            ok = put(BRIGHTNESS, String.format(Locale.US, "%.2f", brightness / 100f));
            if (ok) lastBrightness = brightness;
        }
        String colour = pair(left, right);
        if (force) {
            // The firmware ignores a setting that has not changed, so change it slightly first.
            ok &= put(COLOUR, pair(left ^ 0x010101, right ^ 0x010101));
        } else if (colour.equals(lastColour)) {
            return ok;
        }
        ok &= put(COLOUR, colour);
        lastColour = ok ? colour : null;
        if (ok) driverUsed = false;
        return ok;
    }

    static String pair(int left, int right) {
        return String.format("#ff%06x,#ff%06x", left, right);
    }

    private static String get(String key) {
        String value = Root.run("settings get system " + key);
        return value == null || value.equals("null") ? "" : value;
    }

    private static boolean put(String key, String value) {
        // Quoted because '#' would start a shell comment.
        return Root.run("settings put system " + key + " '" + value.replace("'", "") + "'") != null;
    }

    /** What this device offers, for working out why the lights misbehave. Only reads. */
    static String diagnostics() {
        StringBuilder out = new StringBuilder();
        String[] commands = {
            "settings get system " + SWITCH,
            "settings get system " + COLOUR,
            "settings get system " + BRIGHTNESS,
            "ls /sys/class | tr '\\n' ' '",
            "ls /sys/class/leds | tr '\\n' ' '",
            "ls /sys/class/sn3112l/led /sys/class/sn3112r/led 2>&1 | tr '\\n' ' '",
            "settings list system | grep -iE 'led|light|joystick' | tr '\\n' ' '",
        };
        for (String command : commands) out.append("> ").append(command).append('\n').append(Root.run(command)).append("\n\n");
        return out.toString();
    }
}
