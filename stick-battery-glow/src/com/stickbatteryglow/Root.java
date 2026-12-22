package com.stickbatteryglow;

import android.os.IBinder;
import android.os.Parcel;
import java.nio.charset.StandardCharsets;

/**
 * Runs a shell command through "PServerBinder", the system service in Retroid's own firmware.
 * Transaction 0 takes {command, "1"} and replies with the first line of output.
 * Calls block, so use them off the main thread.
 */
final class Root {
    static IBinder testBinder;

    static boolean available() {
        return binder() != null;
    }

    /** First line of output, "" if there was none, or null if the call failed. */
    static String run(String command) {
        IBinder binder = binder();
        if (binder == null) return null;
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeStringArray(new String[] {command, "1"});
            if (!binder.transact(0, data, reply, 0)) return null;
            byte[] out = reply.createByteArray();
            return out == null ? "" : new String(out, StandardCharsets.UTF_8).trim();
        } catch (Exception e) {
            return null;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private static IBinder binder() {
        if (testBinder != null) return testBinder;
        try {
            return (IBinder) Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String.class).invoke(null, "PServerBinder");
        } catch (Exception e) {
            return null;
        }
    }

    private Root() { }
}
