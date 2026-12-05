package com.pluck.uninstaller;

import android.content.Context;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Removal safety ratings from the community Universal Android Debloater list (GPL-3.0).
 * The list is downloaded on the phone and cached; it is not part of this app.
 */
final class Ratings {
    static final int ANY = 0, SAFE = 1, CAUTION = 2, RISKY = 3, UNSAFE = 4, UNRATED = 5;
    static final String[] NAMES = {"Any safety", "Safe", "Caution", "Risky", "Unsafe", "Unrated"};
    static final int[] COLORS = {0xFFC5D1CC, 0xFF5FD3A8, 0xFFF4D35E, 0xFFFFB86B, 0xFFFF9C86, 0xFF9AA8A3};

    private static final String URL = "https://raw.githubusercontent.com/Universal-Debloater-Alliance/"
            + "universal-android-debloater-next-generation/main/resources/assets/uad_lists.json";
    private static final long MAX_AGE = 7L * 24 * 60 * 60 * 1000;

    static final class Entry {
        int level;
        String description;
    }

    /** Blocking. Returns an empty map if the list was never downloaded and can't be now. */
    static Map<String, Entry> load(Context context) {
        File cache = new File(context.getFilesDir(), "uad_lists.json");
        if (!cache.exists() || System.currentTimeMillis() - cache.lastModified() > MAX_AGE) {
            File temp = new File(context.getFilesDir(), "uad_lists.tmp");
            try {
                Net.download(URL, temp);
                if (!parse(temp).isEmpty()) temp.renameTo(cache);
            } catch (Exception ignored) {
                // Offline: keep using the older copy.
            }
            temp.delete();
        }
        try {
            return parse(cache);
        } catch (Exception e) {
            return new HashMap<String, Entry>();
        }
    }

    private static Map<String, Entry> parse(File file) throws Exception {
        byte[] bytes = new byte[(int) file.length()];
        FileInputStream in = new FileInputStream(file);
        try {
            int off = 0, n;
            while (off < bytes.length && (n = in.read(bytes, off, bytes.length - off)) > 0) off += n;
        } finally {
            in.close();
        }
        JSONObject json = new JSONObject(new String(bytes, "UTF-8"));
        Map<String, Entry> out = new HashMap<String, Entry>();
        for (Iterator<String> it = json.keys(); it.hasNext(); ) {
            String pkg = it.next();
            JSONObject o = json.getJSONObject(pkg);
            String removal = o.optString("removal");
            Entry e = new Entry();
            e.level = "Recommended".equals(removal) ? SAFE : "Advanced".equals(removal) ? CAUTION
                    : "Expert".equals(removal) ? RISKY : "Unsafe".equals(removal) ? UNSAFE : UNRATED;
            e.description = o.optString("description");
            out.put(pkg, e);
        }
        return out;
    }
}
