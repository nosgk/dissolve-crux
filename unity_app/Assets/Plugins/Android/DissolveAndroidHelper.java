package com.dissolvecrux.unity;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Lightweight helper invoked from Unity AndroidJavaObject to copy/cache user-selected
 * audio files or request Android 13+ notification permission cleanly.
 */
public final class DissolveAndroidHelper {
    private DissolveAndroidHelper() {}

    public static void requestNotificationPermissionIfNeeded(Activity activity) {
        if (activity == null) return;
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            if (activity.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                activity.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 7743);
            }
        }
    }

    public static String copyContentUriToInternalDir(Activity activity, String uriStr, String destDir) {
        if (activity == null || uriStr == null || destDir == null) return "";
        try {
            Uri uri = Uri.parse(uriStr);
            String displayName = "imported_" + System.currentTimeMillis() + ".audio";
            try (Cursor c = activity.getContentResolver().query(uri, null, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (idx >= 0) {
                        String n = c.getString(idx);
                        if (n != null && !n.isEmpty()) displayName = n;
                    }
                }
            }
            File dir = new File(destDir);
            if (!dir.exists()) dir.mkdirs();
            File outFile = new File(dir, displayName);
            try (InputStream in = activity.getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(outFile)) {
                if (in == null) return "";
                byte[] buf = new byte[16384];
                int read;
                while ((read = in.read(buf)) > 0) out.write(buf, 0, read);
            }
            return outFile.getAbsolutePath();
        } catch (Throwable t) {
            return "";
        }
    }
}
