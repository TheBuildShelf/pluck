package com.pluck.uninstaller;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity implements Shevery.Listener {
    private static final int BG = 0xFF101413, CARD = 0xFF1B2220, ACCENT = 0xFF5FD3A8,
            PICKED = 0xFF1F3A31, SHEET = 0xFF19211E, ON_ACCENT = 0xFF08251B, DANGER = 0xFFFF9C86,
            MUTED = 0xFF9AA8A3, WARN = 0xFFFFB86B;
    private static final String[] FILTERS = {"User", "System", "Disabled", "Removed", "All"};
    private static final int UNINSTALL = 0, DISABLE = 1, ENABLE = 2, RESTORE = 3;
    private static final String[] VERBS = {"Uninstall", "Disable", "Enable", "Restore"};

    /** Packages the phone needs to stay usable. They cannot be selected. */
    private static final Set<String> ESSENTIAL = new HashSet<String>(Arrays.asList(
            "android", "com.android.systemui", "com.android.settings", "com.android.shell",
            "com.android.phone", "com.android.providers.settings", "com.android.providers.media",
            "com.android.providers.media.module", "com.android.providers.downloads",
            "com.android.packageinstaller", "com.google.android.packageinstaller",
            "com.android.permissioncontroller", "com.google.android.permissioncontroller",
            "com.google.android.webview", "com.android.webview",
            "com.google.android.gms", "com.google.android.gsf",
            Shevery.MANAGER, "moe.shizuku.privileged.api", "com.pluck.uninstaller"));

    private static final class Item {
        String pkg, label;
        boolean system, enabled, installed, locked;
        ApplicationInfo info;
    }

    private final List<Item> all = new ArrayList<Item>();
    private final List<Item> shown = new ArrayList<Item>();
    private final Set<String> selected = new LinkedHashSet<String>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LruCache<String, Drawable> icons = new LruCache<String, Drawable>(120);
    private final Button[] chips = new Button[FILTERS.length];
    private final Button[] actions = new Button[VERBS.length];
    private int filter = 0, safety = Ratings.ANY;
    private final Button[] safetyChips = new Button[Ratings.NAMES.length];
    private Map<String, Ratings.Entry> ratings = new HashMap<String, Ratings.Entry>();
    private final ExecutorService network = Executors.newFixedThreadPool(2);
    private File update;
    private boolean offered;
    private boolean busy;
    private String query = "";
    private TextView status, count;
    private LinearLayout bar, buttons, undoBar;
    private TextView picked, undoText;
    private List<Item> undoList;
    private int undoAction;
    private final Runnable hideUndo = new Runnable() {
        @Override public void run() { dismissUndo(); }
    };
    private BaseAdapter adapter;

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView text(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private Button button(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(44));
        b.setMinimumHeight(dp(44));
        b.setPadding(dp(16), 0, dp(16), 0);
        b.setStateListAnimator(null);
        return b;
    }

    private void paint(Button b, int fill, int color) {
        b.setBackground(round(fill, 24));
        b.setTextColor(color);
    }

    private static LinearLayout.LayoutParams spaced(int width, int height) {
        return new LinearLayout.LayoutParams(width, height);
    }

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setFitsSystemWindows(true);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(16), dp(16), 0);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("Pluck", 32, Color.WHITE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        status = text("", 13, MUTED);
        status.setPadding(dp(14), dp(10), dp(14), dp(10));
        status.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onStatusTap(); }
        });
        header.addView(status);
        content.addView(header);

        EditText search = new EditText(this);
        search.setHint("Search apps");
        search.setSingleLine(true);
        search.setTextColor(Color.WHITE);
        search.setHintTextColor(MUTED);
        search.setTextSize(16);
        search.setBackground(round(CARD, 24));
        search.setPadding(dp(20), 0, dp(20), 0);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                query = s.toString().trim().toLowerCase(Locale.getDefault());
                apply();
            }
        });
        LinearLayout.LayoutParams searchSize = spaced(-1, dp(48));
        searchSize.setMargins(0, dp(14), 0, dp(10));
        content.addView(search, searchSize);

        HorizontalScrollView scroll = new HorizontalScrollView(this);
        LinearLayout row = new LinearLayout(this);
        for (int i = 0; i < FILTERS.length; i++) {
            final int index = i;
            chips[i] = button(FILTERS[i]);
            chips[i].setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    filter = index;
                    selected.clear();
                    apply();
                }
            });
            LinearLayout.LayoutParams chipSize = spaced(-2, dp(44));
            chipSize.rightMargin = dp(8);
            row.addView(chips[i], chipSize);
        }
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(row);
        content.addView(scroll);

        HorizontalScrollView safetyScroll = new HorizontalScrollView(this);
        safetyScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout safetyRow = new LinearLayout(this);
        for (int i = 0; i < Ratings.NAMES.length; i++) {
            final int level = i;
            safetyChips[i] = button(Ratings.NAMES[i]);
            safetyChips[i].setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (level != Ratings.ANY && ratings.isEmpty()) {
                        message("Ratings not loaded", "Connect to the internet and reopen Pluck to download them.");
                        return;
                    }
                    safety = level;
                    selected.clear();
                    apply();
                }
            });
            LinearLayout.LayoutParams size = spaced(-2, dp(44));
            size.rightMargin = dp(8);
            safetyRow.addView(safetyChips[i], size);
        }
        safetyScroll.addView(safetyRow);
        LinearLayout.LayoutParams safetySize = spaced(-1, -2);
        safetySize.topMargin = dp(8);
        content.addView(safetyScroll, safetySize);

        count = text("Loading apps…", 12, MUTED);
        count.setPadding(dp(4), dp(8), 0, dp(8));
        content.addView(count);

        ListView list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(dp(8));
        list.setSelector(new android.graphics.drawable.ColorDrawable(0));
        list.setVerticalScrollBarEnabled(false);
        adapter = new AppAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                Item item = shown.get(pos);
                if (item.locked) {
                    message("Protected", item.label + " is needed by your phone or by Pluck, so it can't be changed.");
                    return;
                }
                if (!selected.remove(item.pkg)) selected.add(item.pkg);
                updateBar();
                adapter.notifyDataSetChanged();
            }
        });
        content.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));

        undoBar = new LinearLayout(this);
        undoBar.setGravity(Gravity.CENTER_VERTICAL);
        undoBar.setBackground(round(0xFF2C3A35, 16));
        undoBar.setPadding(dp(18), dp(4), dp(8), dp(4));
        undoText = text("", 14, Color.WHITE);
        undoText.setMaxLines(2);
        undoText.setEllipsize(TextUtils.TruncateAt.END);
        undoBar.addView(undoText, new LinearLayout.LayoutParams(0, -2, 1));
        Button undo = button("Undo");
        paint(undo, 0, ACCENT);
        undo.setTypeface(Typeface.DEFAULT_BOLD);
        undo.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { undo(); }
        });
        undoBar.addView(undo);
        undoBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams undoSize = spaced(-1, -2);
        undoSize.setMargins(dp(12), dp(8), dp(12), dp(8));
        root.addView(undoBar, undoSize);

        bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setPadding(dp(16), dp(10), dp(16), dp(14));
        GradientDrawable sheet = new GradientDrawable();
        sheet.setColor(SHEET);
        float r = dp(28);
        sheet.setCornerRadii(new float[] {r, r, r, r, 0, 0, 0, 0});
        bar.setBackground(sheet);
        picked = text("", 14, MUTED);
        picked.setPadding(dp(4), 0, 0, dp(8));
        bar.addView(picked);
        buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.RIGHT);
        int[] order = {RESTORE, ENABLE, DISABLE, UNINSTALL};
        for (int k = 0; k < order.length; k++) {
            final int action = order[k];
            actions[action] = button(VERBS[action]);
            if (action == UNINSTALL) paint(actions[action], DANGER, 0xFF2B0A04);
            else if (action == DISABLE) paint(actions[action], 0xFF33443D, Color.WHITE);
            else paint(actions[action], ACCENT, ON_ACCENT);
            actions[action].setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { confirm(action); }
            });
            LinearLayout.LayoutParams size = spaced(-2, dp(48));
            size.leftMargin = dp(8);
            buttons.addView(actions[action], size);
        }
        HorizontalScrollView buttonScroll = new HorizontalScrollView(this);
        buttonScroll.setFillViewport(true);
        buttonScroll.addView(buttons);
        bar.addView(buttonScroll);
        root.addView(bar);
        setContentView(root);
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                Item item = shown.get(pos);
                Ratings.Entry e = ratings.get(item.pkg);
                message(item.label, item.pkg + "\n\nSafety: " + Ratings.NAMES[level(item)] + "\n\n"
                        + (e == null || e.description.length() == 0 ? "No description available." : e.description)
                        + "\n\nRatings: Universal Android Debloater");
                return true;
            }
        });
        apply();
        fetchOnline();
    }

    private int level(Item i) {
        Ratings.Entry e = ratings.get(i.pkg);
        return e == null ? Ratings.UNRATED : e.level;
    }

    private void fetchOnline() {
        network.execute(new Runnable() {
            @Override public void run() {
                final Map<String, Ratings.Entry> loaded = Ratings.load(getApplicationContext());
                main.post(new Runnable() {
                    @Override public void run() {
                        ratings = loaded;
                        apply();
                    }
                });
            }
        });
        network.execute(new Runnable() {
            @Override public void run() {
                try {
                    final File apk = Updater.fetch(getApplicationContext());
                    if (apk == null) return;
                    main.post(new Runnable() {
                        @Override public void run() {
                            update = apk;
                            offerUpdate();
                        }
                    });
                } catch (Exception ignored) {
                    // Offline or no release yet; try again next launch.
                }
            }
        });
    }

    private void offerUpdate() {
        if (update == null || offered || busy || isFinishing()) return;
        offered = true;
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Update ready")
                .setMessage("A newer version of Pluck has been downloaded.")
                .setNegativeButton("Later", null)
                .setPositiveButton("Install", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        try {
                            Updater.install(MainActivity.this, update);
                        } catch (Exception e) {
                            message("Update failed", String.valueOf(e.getMessage()));
                        }
                    }
                }).show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Shevery.listener = this;
        Shevery.connect(this);
        onStateChanged();
        load();
    }

    @Override
    protected void onDestroy() {
        if (Shevery.listener == this) Shevery.listener = null;
        worker.shutdown();
        network.shutdown();
        super.onDestroy();
    }

    @Override
    public void onStateChanged() {
        main.post(new Runnable() {
            @Override public void run() {
                boolean ready = Shevery.granted();
                status.setText(ready ? "Shevery connected" : Shevery.alive() ? "Tap to allow" : "Tap to connect");
                int color = ready ? ACCENT : WARN;
                status.setTextColor(color);
                GradientDrawable pill = round(0, 20);
                pill.setStroke(dp(1), color);
                status.setBackground(pill);
                updateBar();
            }
        });
    }

    private void onStatusTap() {
        Shevery.connect(this);
        if (Shevery.alive()) {
            if (!Shevery.granted()) Shevery.requestPermission();
        } else {
            Intent open = getPackageManager().getLaunchIntentForPackage(Shevery.MANAGER);
            if (open != null) startActivity(open);
            else message("Shevery not found", "Install Shevery and start its service, then come back.");
        }
        onStateChanged();
    }

    private void load() {
        if (worker.isShutdown()) return;
        worker.execute(new Runnable() {
            @Override public void run() {
                PackageManager pm = getPackageManager();
                Set<String> essential = new HashSet<String>(ESSENTIAL);
                // Also protect the home screen and keyboard in use right now.
                ResolveInfo home = pm.resolveActivity(new Intent(Intent.ACTION_MAIN)
                        .addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
                if (home != null) essential.add(home.activityInfo.packageName);
                String ime = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
                if (ime != null) essential.add(ime.split("/")[0]);

                final List<Item> found = new ArrayList<Item>();
                for (ApplicationInfo a : pm.getInstalledApplications(PackageManager.GET_UNINSTALLED_PACKAGES)) {
                    Item i = new Item();
                    i.info = a;
                    i.pkg = a.packageName;
                    i.label = String.valueOf(a.loadLabel(pm));
                    i.system = (a.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                    i.installed = (a.flags & ApplicationInfo.FLAG_INSTALLED) != 0;
                    i.enabled = a.enabled;
                    i.locked = essential.contains(a.packageName);
                    if (i.installed || i.system) found.add(i);
                }
                Collections.sort(found, new Comparator<Item>() {
                    @Override public int compare(Item x, Item y) { return x.label.compareToIgnoreCase(y.label); }
                });
                main.post(new Runnable() {
                    @Override public void run() {
                        all.clear();
                        all.addAll(found);
                        apply();
                    }
                });
            }
        });
    }

    private boolean matches(Item i) {
        switch (filter) {
            case 0: return i.installed && !i.system;
            case 1: return i.installed && i.system;
            case 2: return i.installed && !i.enabled;
            case 3: return !i.installed;
            default: return true;
        }
    }

    private void apply() {
        if (adapter == null) return;
        shown.clear();
        for (Item i : all) {
            if (matches(i) && (safety == Ratings.ANY || level(i) == safety) && (query.length() == 0
                    || i.label.toLowerCase(Locale.getDefault()).contains(query)
                    || i.pkg.toLowerCase(Locale.ROOT).contains(query))) shown.add(i);
        }
        for (int c = 0; c < chips.length; c++) {
            paint(chips[c], c == filter ? ACCENT : CARD, c == filter ? ON_ACCENT : 0xFFC5D1CC);
        }
        for (int c = 0; c < safetyChips.length; c++) {
            paint(safetyChips[c], c == safety ? Ratings.COLORS[c] : CARD, c == safety ? ON_ACCENT : Ratings.COLORS[c]);
        }
        count.setText(all.isEmpty() ? "Loading apps…" : shown.size() + " apps · hold one for details");
        updateBar();
        adapter.notifyDataSetChanged();
    }

    private List<Item> targets(int action) {
        List<Item> out = new ArrayList<Item>();
        for (Item i : all) {
            if (!selected.contains(i.pkg) || i.locked) continue;
            boolean fits = action == UNINSTALL ? i.installed
                    : action == DISABLE ? i.installed && i.enabled
                    : action == ENABLE ? i.installed && !i.enabled
                    : !i.installed;
            if (fits) out.add(i);
        }
        return out;
    }

    private void updateBar() {
        if (bar == null) return;
        bar.setVisibility(selected.isEmpty() ? View.GONE : View.VISIBLE);
        picked.setText(selected.size() + " selected");
        for (int a = 0; a < actions.length; a++) {
            int n = targets(a).size();
            actions[a].setVisibility(n > 0 ? View.VISIBLE : View.GONE);
            actions[a].setText(n == selected.size() ? VERBS[a] : VERBS[a] + " " + n);
            actions[a].setEnabled(!busy);
        }
    }

    private void confirm(final int action) {
        if (!Shevery.granted()) {
            onStatusTap();
            return;
        }
        final List<Item> list = targets(action);
        StringBuilder body = new StringBuilder();
        boolean system = false;
        for (Item i : list) {
            if (level(i) == Ratings.UNSAFE || level(i) == Ratings.RISKY) {
                body.append(Ratings.NAMES[level(i)].toUpperCase(Locale.ROOT)).append(": ");
            }
            body.append(i.label).append(i.system ? "  (system)" : "").append('\n').append(i.pkg).append("\n\n");
            system |= i.system;
        }
        if (system && (action == UNINSTALL || action == DISABLE)) {
            body.append("Warning: removing system apps can break phone features. ")
                    .append("If you're unsure, use Disable first.");
        }
        if (action == UNINSTALL) body.append("\n\nUser apps and their data are deleted for good.");
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(VERBS[action] + " " + list.size() + " app(s)?")
                .setMessage(body.toString().trim())
                .setNegativeButton("Cancel", null)
                .setPositiveButton(VERBS[action], new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { perform(action, list); }
                }).show();
    }

    private void perform(final int action, final List<Item> list) {
        if (busy) return;
        busy = true;
        dismissUndo();
        count.setText("Working…");
        updateBar();
        final String user = String.valueOf(Process.myUid() / 100000);
        worker.execute(new Runnable() {
            @Override public void run() {
                int ok = 0;
                final List<Item> reversible = new ArrayList<Item>();
                final List<String> failed = new ArrayList<String>();
                for (Item i : list) {
                    try {
                        String out;
                        if (action == UNINSTALL) out = Shevery.run("pm", "uninstall", "--user", user, i.pkg);
                        else if (action == DISABLE) out = Shevery.run("pm", "disable-user", "--user", user, i.pkg);
                        else if (action == ENABLE) out = Shevery.run("pm", "enable", "--user", user, i.pkg);
                        else out = Shevery.run("cmd", "package", "install-existing", "--user", user, i.pkg);
                        boolean good = action == UNINSTALL ? out.contains("Success")
                                : action == DISABLE ? out.contains("new state: disabled")
                                : action == ENABLE ? out.contains("new state: enabled")
                                : out.contains("installed for user");
                        if (good) {
                            ok++;
                            // User apps are gone for good once uninstalled, so only these can be undone.
                            if (action == DISABLE || (action == UNINSTALL && i.system)) reversible.add(i);
                        }
                        else failed.add(i.label + ": " + (TextUtils.isEmpty(out) ? "no response" : out));
                    } catch (Exception e) {
                        failed.add(i.label + ": " + e.getMessage());
                    }
                }
                final int done = ok;
                main.post(new Runnable() {
                    @Override public void run() {
                        busy = false;
                        selected.clear();
                        load();
                        apply();
                        if (isFinishing()) return;
                        if (!reversible.isEmpty()) showUndo(action, reversible);
                        if (!failed.isEmpty()) {
                            message(done + " of " + list.size() + " done", TextUtils.join("\n\n", failed));
                        } else if (reversible.size() < done) {
                            android.widget.Toast.makeText(MainActivity.this,
                                    VERBS[action] + ": " + done + " done", android.widget.Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        });
    }

    private void showUndo(int action, List<Item> list) {
        undoAction = action;
        undoList = list;
        String what = list.size() == 1 ? list.get(0).label : list.size() + " apps";
        undoText.setText((action == DISABLE ? "Disabled " : "Uninstalled ") + what);
        undoBar.setVisibility(View.VISIBLE);
        main.postDelayed(hideUndo, 10000);
    }

    private void dismissUndo() {
        main.removeCallbacks(hideUndo);
        undoList = null;
        if (undoBar != null) undoBar.setVisibility(View.GONE);
    }

    private void undo() {
        if (undoList == null || busy) return;
        perform(undoAction == DISABLE ? ENABLE : RESTORE, undoList);
    }

    private void message(String title, String body) {
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(title).setMessage(body).setPositiveButton("OK", null).show();
    }

    private final class AppAdapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int p) { return shown.get(p); }
        @Override public long getItemId(int p) { return p; }

        @Override
        public View getView(int position, View convert, ViewGroup parent) {
            LinearLayout row = (LinearLayout) convert;
            if (row == null) {
                row = new LinearLayout(MainActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(14), dp(12), dp(8), dp(12));
                row.addView(new ImageView(MainActivity.this), new LinearLayout.LayoutParams(dp(42), dp(42)));
                LinearLayout names = new LinearLayout(MainActivity.this);
                names.setOrientation(LinearLayout.VERTICAL);
                names.setPadding(dp(14), 0, dp(8), 0);
                names.addView(text("", 16, Color.WHITE));
                names.addView(text("", 12, MUTED));
                row.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
                CheckBox box = new CheckBox(MainActivity.this);
                box.setClickable(false);
                box.setFocusable(false);
                box.setButtonTintList(ColorStateList.valueOf(ACCENT));
                row.addView(box);
            }
            Item item = shown.get(position);
            Drawable icon = icons.get(item.pkg);
            if (icon == null) {
                icon = item.info.loadIcon(getPackageManager());
                icons.put(item.pkg, icon);
            }
            ((ImageView) row.getChildAt(0)).setImageDrawable(icon);
            LinearLayout names = (LinearLayout) row.getChildAt(1);
            ((TextView) names.getChildAt(0)).setText(item.label);
            String tags = (item.locked ? "Protected · " : "") + (item.system ? "System · " : "")
                    + (!item.installed ? "Removed · " : !item.enabled ? "Disabled · " : "");
            if (!ratings.isEmpty() && level(item) != Ratings.UNRATED) {
                tags = Ratings.NAMES[level(item)] + " · " + tags;
            }
            ((TextView) names.getChildAt(1)).setText(tags + item.pkg);
            ((TextView) names.getChildAt(1)).setTextColor(level(item) == Ratings.UNRATED ? MUTED : Ratings.COLORS[level(item)]);
            CheckBox box = (CheckBox) row.getChildAt(2);
            box.setChecked(selected.contains(item.pkg));
            box.setVisibility(item.locked ? View.INVISIBLE : View.VISIBLE);
            row.setBackground(round(selected.contains(item.pkg) ? PICKED : CARD, 20));
            return row;
        }
    }
}
