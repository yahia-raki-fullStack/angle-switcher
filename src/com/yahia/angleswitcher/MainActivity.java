package com.yahia.angleswitcher;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class MainActivity extends Activity {
    private static final class AppEntry {
        final String packageName;
        final String label;
        final Drawable icon;

        AppEntry(String packageName, String label, Drawable icon) {
            this.packageName = packageName;
            this.label = label;
            this.icon = icon;
        }
    }

    private static final class Row {
        ImageView icon;
        TextView label;
        TextView detail;
        Switch toggle;
    }

    private final List<AppEntry> allApps = new ArrayList<>();
    private final List<AppEntry> shownApps = new ArrayList<>();
    private final AppAdapter adapter = new AppAdapter();
    private Map<String, String> drivers = new LinkedHashMap<>();
    private LinearLayout setupPanel;
    private TextView status;
    private TextView empty;
    private EditText search;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(buildLayout());
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
        loadApps();
    }

    private View buildLayout() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        status = text(14);
        status.setPadding(dp(20), dp(12), dp(20), dp(4));
        root.addView(status);

        setupPanel = new LinearLayout(this);
        setupPanel.setOrientation(LinearLayout.VERTICAL);
        setupPanel.setPadding(dp(20), dp(4), dp(20), dp(8));
        TextView command = text(13);
        command.setText(grantCommand());
        command.setTypeface(android.graphics.Typeface.MONOSPACE);
        command.setTextIsSelectable(true);
        setupPanel.addView(command);
        Button copy = new Button(this);
        copy.setText("Copy command");
        copy.setOnClickListener(v -> {
            getSystemService(ClipboardManager.class)
                    .setPrimaryClip(ClipData.newPlainText("ADB command", grantCommand()));
            toast("Copied");
        });
        setupPanel.addView(copy, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(setupPanel);

        search = new EditText(this);
        search.setHint("Search apps");
        search.setSingleLine(true);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { filter(); }
        });
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchParams.setMargins(dp(16), dp(4), dp(16), dp(4));
        root.addView(search, searchParams);

        empty = text(15);
        empty.setText("Loading apps…");
        empty.setPadding(dp(20), dp(24), dp(20), dp(24));
        root.addView(empty);

        ListView list = new ListView(this);
        list.setAdapter(adapter);
        list.setEmptyView(empty);
        list.setOnItemClickListener((parent, view, position, id) -> toggle(shownApps.get(position)));
        root.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        return root;
    }

    private String grantCommand() {
        return "adb shell pm grant " + getPackageName() + " " + Manifest.permission.WRITE_SECURE_SETTINGS;
    }

    private boolean hasPermission() {
        return checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS)
                == PackageManager.PERMISSION_GRANTED;
    }

    private boolean phoneHasAngle() {
        if (new File("/system/lib64/libEGL_angle.so").exists()) return true;
        try {
            getPackageManager().getPackageInfo("com.android.angle", 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private void refreshStatus() {
        boolean allowed = hasPermission();
        setupPanel.setVisibility(allowed ? View.GONE : View.VISIBLE);
        if (!allowed) {
            status.setText("One-time setup: run this command from a PC or Termux, then come back here.");
        } else if (!phoneHasAngle()) {
            status.setText("ANGLE was not found on this phone, so switching may do nothing.");
        } else {
            status.setText("Turn on ANGLE for a game that shows a black screen, then close and reopen the game.");
        }
    }

    private void loadApps() {
        new Thread(() -> {
            PackageManager pm = getPackageManager();
            Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<AppEntry> loaded = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (ResolveInfo info : pm.queryIntentActivities(launcher, 0)) {
                String name = info.activityInfo.packageName;
                if (name.equals(getPackageName()) || !seen.add(name)) continue;
                loaded.add(new AppEntry(name,
                        info.activityInfo.applicationInfo.loadLabel(pm).toString(),
                        info.activityInfo.applicationInfo.loadIcon(pm)));
            }
            Map<String, String> current;
            String error = null;
            try {
                current = DriverSettings.read(getContentResolver());
            } catch (RuntimeException e) {
                current = new LinkedHashMap<>();
                error = "Could not read the driver list: " + e.getMessage();
            }
            Map<String, String> finalCurrent = current;
            String finalError = error;
            // Apps already on ANGLE come first.
            Collections.sort(loaded, (a, b) -> {
                boolean angleA = DriverSettings.usesAngle(finalCurrent, a.packageName);
                boolean angleB = DriverSettings.usesAngle(finalCurrent, b.packageName);
                if (angleA != angleB) return angleA ? -1 : 1;
                return a.label.compareToIgnoreCase(b.label);
            });
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                drivers = finalCurrent;
                allApps.clear();
                allApps.addAll(loaded);
                empty.setText("No apps found");
                if (finalError != null) status.setText(finalError);
                filter();
            });
        }).start();
    }

    private void filter() {
        String wanted = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        shownApps.clear();
        for (AppEntry app : allApps) {
            if (app.label.toLowerCase(Locale.ROOT).contains(wanted)
                    || app.packageName.toLowerCase(Locale.ROOT).contains(wanted)) {
                shownApps.add(app);
            }
        }
        adapter.notifyDataSetChanged();
    }

    private void toggle(AppEntry app) {
        if (!hasPermission()) {
            toast("Do the one-time setup first");
            return;
        }
        boolean enable = !DriverSettings.usesAngle(drivers, app.packageName);
        try {
            DriverSettings.setAngle(getContentResolver(), app.packageName, enable);
            drivers = DriverSettings.read(getContentResolver());
        } catch (RuntimeException e) {
            new AlertDialog.Builder(this)
                    .setTitle("Could not change the driver")
                    .setMessage(String.valueOf(e.getMessage()))
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        adapter.notifyDataSetChanged();
        new AlertDialog.Builder(this)
                .setTitle(app.label)
                .setMessage((enable ? "Set to ANGLE." : "Back to the normal driver.")
                        + " If it is open, tap App info, then Force stop, and open it again.")
                .setPositiveButton("App info", (d, w) -> startActivity(new Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", app.packageName, null))))
                .setNegativeButton("Done", null)
                .show();
    }

    private final class AppAdapter extends BaseAdapter {
        @Override public int getCount() { return shownApps.size(); }
        @Override public Object getItem(int position) { return shownApps.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View reused, ViewGroup parent) {
            View view = reused == null ? createRow() : reused;
            Row row = (Row) view.getTag();
            AppEntry app = shownApps.get(position);
            boolean angle = DriverSettings.usesAngle(drivers, app.packageName);
            row.icon.setImageDrawable(app.icon);
            row.label.setText(app.label);
            row.detail.setText(angle ? "ANGLE" : "Normal driver");
            row.toggle.setChecked(angle);
            return view;
        }

        private View createRow() {
            Row row = new Row();
            LinearLayout line = new LinearLayout(MainActivity.this);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setPadding(dp(20), dp(10), dp(20), dp(10));
            line.setMinimumHeight(dp(64));

            row.icon = new ImageView(MainActivity.this);
            line.addView(row.icon, new LinearLayout.LayoutParams(dp(40), dp(40)));

            LinearLayout words = new LinearLayout(MainActivity.this);
            words.setOrientation(LinearLayout.VERTICAL);
            words.setPadding(dp(16), 0, dp(12), 0);
            row.label = text(16);
            row.label.setSingleLine(true);
            row.label.setEllipsize(TextUtils.TruncateAt.END);
            row.detail = text(13);
            row.detail.setAlpha(0.7f);
            words.addView(row.label);
            words.addView(row.detail);
            line.addView(words, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

            // The whole row handles the tap, so the switch only shows the state.
            row.toggle = new Switch(MainActivity.this);
            row.toggle.setClickable(false);
            row.toggle.setFocusable(false);
            line.addView(row.toggle);
            line.setTag(row);
            return line;
        }
    }

    private TextView text(int sp) {
        TextView view = new TextView(this);
        view.setTextSize(sp);
        view.setTextColor(getColorFromTheme());
        return view;
    }

    private int getColorFromTheme() {
        android.content.res.TypedArray values =
                obtainStyledAttributes(new int[] {android.R.attr.textColorPrimary});
        try {
            return values.getColor(0, 0xFF808080);
        } finally {
            values.recycle();
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
