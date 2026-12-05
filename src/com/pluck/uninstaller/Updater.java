package com.pluck.uninstaller;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Scanner;

/** Downloads newer releases from GitHub. Android only installs ones signed with the same key. */
final class Updater {
    private static final String LATEST = "https://api.github.com/repos/TheBuildShelf/pluck/releases/latest";
    private static final String ASSETS = "https://github.com/TheBuildShelf/pluck/releases/download/";

    /** Blocking. Returns a downloaded, newer APK, or null if there is none. */
    static File fetch(Context context) throws Exception {
        PackageInfo mine = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
        File json = new File(context.getCacheDir(), "release.json");
        Net.download(LATEST, json);
        Scanner scanner = new Scanner(json, "UTF-8").useDelimiter("\\A");
        JSONObject release = new JSONObject(scanner.next());
        scanner.close();
        if (!newer(release.getString("tag_name"), mine.versionName)) return null;
        JSONArray assets = release.getJSONArray("assets");
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            String url = asset.getString("browser_download_url");
            if (!"Pluck.apk".equals(asset.getString("name")) || !url.startsWith(ASSETS)) continue;
            // One file per release, and only a complete download gets the final name.
            String tag = release.getString("tag_name").replaceAll("[^0-9A-Za-z.]", "");
            File apk = new File(context.getCacheDir(), "update-" + tag + ".apk");
            if (!isUpdate(context, apk, mine)) {
                File part = new File(context.getCacheDir(), "update.part");
                Net.download(url, part);
                if (!part.renameTo(apk)) throw new IOException("Could not save update");
            }
            return isUpdate(context, apk, mine) ? apk : null;
        }
        return null;
    }

    private static boolean isUpdate(Context context, File apk, PackageInfo mine) {
        if (!apk.exists()) return false;
        PackageInfo p = context.getPackageManager().getPackageArchiveInfo(apk.getPath(), 0);
        return p != null && mine.packageName.equals(p.packageName) && p.versionCode > mine.versionCode;
    }

    static boolean newer(String tag, String current) {
        String[] a = tag.replaceFirst("^v", "").split("\\.");
        String[] b = current.split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length ? Integer.parseInt(a[i]) : 0;
            int y = i < b.length ? Integer.parseInt(b[i]) : 0;
            if (x != y) return x > y;
        }
        return false;
    }

    /** Hands the APK to Android's installer, which asks the user to confirm. */
    static void install(Context context, File apk) throws IOException {
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        int id = installer.createSession(new PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL));
        PackageInstaller.Session session = installer.openSession(id);
        try {
            InputStream in = new FileInputStream(apk);
            OutputStream out = session.openWrite("pluck", 0, apk.length());
            try {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                session.fsync(out);
            } finally {
                out.close();
                in.close();
            }
            int mutable = Build.VERSION.SDK_INT >= 31 ? 0x02000000 : 0; // FLAG_MUTABLE
            PendingIntent result = PendingIntent.getBroadcast(context, id,
                    new Intent(context, InstallReceiver.class), PendingIntent.FLAG_UPDATE_CURRENT | mutable);
            session.commit(result.getIntentSender());
        } finally {
            session.close();
        }
    }
}
