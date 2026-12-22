package com.stickbatteryglow;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Starts the lights again after a restart or an app update, if they were on. */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (context.getSharedPreferences(GlowService.PREFS, Context.MODE_PRIVATE).getBoolean("on", false))
            GlowService.start(context, null);
    }
}
