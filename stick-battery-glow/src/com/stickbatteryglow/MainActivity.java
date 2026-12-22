package com.stickbatteryglow;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/** The one settings screen. Standard widgets only, so touch and the D-pad both work. */
public class MainActivity extends Activity {
    private static final String[] NAMES = {"No light", "Red", "Orange", "Amber", "Yellow", "Green", "Cyan", "Blue", "Purple", "Pink", "White"};
    private static final int[] VALUES = {Colours.OFF, 0xff0000, 0xff3c00, 0xff6e00, 0xffc800, 0x00ff00, 0x00ffff, 0x0000ff, 0x8000ff, 0xff0080, 0xffffff};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private LinearLayout page;
    private TextView status;

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            status.setText(GlowService.status);
            handler.postDelayed(this, 500);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences(GlowService.PREFS, MODE_PRIVATE);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(24), dp(8), dp(24), dp(24));

        status = text("", 20);
        final Switch on = toggle("Light the sticks by battery level", prefs.getBoolean("on", false));
        on.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean checked) {
                prefs.edit().putBoolean("on", checked).apply();
                GlowService.start(MainActivity.this, checked ? null : GlowService.TURN_OFF);
            }
        });
        Switch rainbow = toggle("Rainbow while charging", prefs.getBoolean("rainbow", true));
        rainbow.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean checked) {
                prefs.edit().putBoolean("rainbow", checked).apply();
            }
        });

        final TextView label = text("", 16);
        SeekBar brightness = new SeekBar(this);
        brightness.setMin(1);
        brightness.setMax(20);
        brightness.setProgress(prefs.getInt("brightness", 50) / 5);
        label.setText("Brightness: " + brightness.getProgress() * 5 + "%");
        brightness.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) {
                label.setText("Brightness: " + value * 5 + "%");
                prefs.edit().putInt("brightness", value * 5).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        page.addView(brightness, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)));

        levelRow(2, "High", "% and above");
        levelRow(1, "Middle", "%");
        levelRow(0, "Low", "% and below");

        LinearLayout tests = row();
        testButton(tests, "Test colours", GlowService.TEST_COLOURS, on);
        testButton(tests, "Test rainbow", GlowService.TEST_RAINBOW, on);
        button(tests, "Copy diagnostics").setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { copyDiagnostics(); }
        });

        ScrollView scroll = new ScrollView(this);
        scroll.addView(page);
        setContentView(scroll);

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
    }

    @Override protected void onResume() {
        super.onResume();
        if (prefs.getBoolean("on", false)) GlowService.start(this, null);
        refresh.run();
    }

    @Override protected void onPause() {
        handler.removeCallbacks(refresh);
        super.onPause();
    }

    /** One colour button with a slider for the battery level it belongs to, in steps of 5%. */
    private void levelRow(final int index, String name, final String suffix) {
        LinearLayout row = row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        colourButton(row, name, GlowService.COLOUR_KEYS[index], GlowService.COLOURS[index]);

        SeekBar bar = new SeekBar(this);
        bar.setMin(1);
        bar.setMax(20);
        bar.setContentDescription(name + " battery level");
        row.addView(bar, new LinearLayout.LayoutParams(0, dp(40), 3));
        final TextView value = new TextView(this);
        value.setTextSize(16);
        row.addView(value, new LinearLayout.LayoutParams(dp(120), ViewGroup.LayoutParams.WRAP_CONTENT));

        int level = levels()[index];
        bar.setProgress(level / 5);
        value.setText(level + suffix);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean user) {
                int level = Colours.allowedLevel(index, progress * 5, levels(), 5);
                if (level != progress * 5) {
                    bar.setProgress(level / 5); // stopped by a neighbour; this calls back with the allowed level
                    return;
                }
                value.setText(level + suffix);
                prefs.edit().putInt(GlowService.LEVEL_KEYS[index], level).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
    }

    private int[] levels() {
        return GlowService.read(prefs, GlowService.LEVEL_KEYS, GlowService.LEVELS);
    }

    private void colourButton(LinearLayout row, final String name, final String key, final int fallback) {
        final Button button = button(row, name);
        show(button, name, prefs.getInt(key, fallback));
        button.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                new AlertDialog.Builder(MainActivity.this).setTitle(name + " battery colour").setItems(NAMES, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        prefs.edit().putInt(key, VALUES[which]).apply();
                        show(button, name, VALUES[which]);
                    }
                }).show();
            }
        });
    }

    private void show(Button button, String name, int colour) {
        boolean off = colour == Colours.OFF;
        button.setText(off ? name + ": off" : name);
        android.graphics.drawable.GradientDrawable dot = new android.graphics.drawable.GradientDrawable();
        dot.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        if (off) dot.setStroke(dp(2), 0xff9aa0a6);
        else dot.setColor(ColorStateList.valueOf(0xff000000 | colour));
        dot.setSize(dp(16), dp(16));
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(dot, null, null, null);
    }

    private void testButton(LinearLayout row, String name, final String action, final Switch on) {
        button(row, name).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (on.isChecked()) GlowService.start(MainActivity.this, action);
                else Toast.makeText(MainActivity.this, "Turn the lights on first", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void copyDiagnostics() {
        new Thread() {
            @Override public void run() {
                final String report = Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE
                        + ", " + Build.DISPLAY + "\nService found: " + Root.available() + "\nStatus: " + GlowService.status
                        + "\n\n" + Leds.diagnostics();
                handler.post(new Runnable() {
                    @Override public void run() {
                        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("diagnostics", report));
                        if (!isFinishing()) new AlertDialog.Builder(MainActivity.this).setTitle("Copied to clipboard")
                                .setMessage(report).setPositiveButton("Close", null).show();
                    }
                });
            }
        }.start();
    }

    private TextView text(String value, int size) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setPadding(0, dp(12), 0, dp(4));
        page.addView(view);
        return view;
    }

    private Switch toggle(String name, boolean checked) {
        Switch view = new Switch(this);
        view.setText(name);
        view.setTextSize(16);
        view.setChecked(checked);
        page.addView(view, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
        return view;
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        page.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private Button button(LinearLayout row, String name) {
        Button button = new Button(this);
        button.setText(name);
        button.setAllCaps(false);
        row.addView(button, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return button;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
