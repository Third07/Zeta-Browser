package com.third07.zetabrowser;

import android.app.DownloadManager;
import android.content.Context;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.webkit.MimeTypeMap;
import android.webkit.URLUtil;
import android.widget.Toast;

import org.mozilla.geckoview.WebResponse;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Map;

/**
 * Saves the engine's own response stream, so downloads keep the page's login
 * cookies and use the engine's up-to-date HTTPS support instead of Android 4.4's.
 */
final class Downloads {
    static String header(WebResponse response, String name) {
        for (Map.Entry<String, String> e : response.headers.entrySet()) {
            if (e.getKey().equalsIgnoreCase(name)) return e.getValue();
        }
        return null;
    }

    static String fileName(WebResponse response) {
        String type = header(response, "Content-Type");
        if (type != null) type = type.split(";")[0].trim();
        String name = URLUtil.guessFileName(response.uri,
                header(response, "Content-Disposition"), type);
        return name.replaceAll("[\\\\/:*?\"<>|]", "_");
    }

    static void save(Context context, WebResponse response) {
        final Context app = context.getApplicationContext();
        final Handler ui = new Handler(Looper.getMainLooper());
        final InputStream body = response.body;
        if (body == null) {
            toast(app, "Nothing to download");
            return;
        }
        final String name = fileName(response);
        toast(app, "Downloading " + name);
        new Thread(() -> {
            File target = null;
            try (InputStream in = body) {
                File dir = Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS);
                if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("No storage");
                target = unused(dir, name);
                try (OutputStream out = new FileOutputStream(target)) {
                    byte[] buffer = new byte[16 * 1024];
                    int n;
                    while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
                }
                register(app, target);
                final String saved = target.getName();
                ui.post(() -> toast(app, "Saved to Downloads: " + saved));
            } catch (Exception e) {
                if (target != null) target.delete();
                ui.post(() -> toast(app, "Download failed: " + name));
            }
        }).start();
    }

    private static File unused(File dir, String name) {
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        File f = new File(dir, name);
        for (int i = 1; f.exists(); i++) f = new File(dir, stem + " (" + i + ")" + ext);
        return f;
    }

    private static void register(Context app, File file) {
        String name = file.getName();
        String ext = name.substring(name.lastIndexOf('.') + 1).toLowerCase(java.util.Locale.US);
        String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        DownloadManager manager =
                (DownloadManager) app.getSystemService(Context.DOWNLOAD_SERVICE);
        try {
            manager.addCompletedDownload(name, name, true,
                    type == null ? "application/octet-stream" : type,
                    file.getAbsolutePath(), Math.max(1, file.length()), true);
        } catch (Exception ignored) {
            // The file is already saved; only the system list entry is missing.
        }
    }

    private static void toast(Context c, String message) {
        Toast.makeText(c, message, Toast.LENGTH_SHORT).show();
    }
}
