package com.yahia.angleswitcher;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.TypedArray;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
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
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class MainActivity extends Activity {
    private static final class AppEntry {
        final String packageName;
        final String label;
        final Drawable icon;
        final boolean systemOnly;

        AppEntry(String packageName, String label, Drawable icon, boolean systemOnly) {
            this.packageName = packageName;
            this.label = label;
            this.icon = icon;
            this.systemOnly = systemOnly;
        }
    }

    private static final class Row {
        ImageView icon;
        TextView label;
        TextView detail;
    }

    private final List<AppEntry> allApps = new ArrayList<>();
    private final List<AppEntry> shownApps = new ArrayList<>();
    private final AppAdapter adapter = new AppAdapter();
    private Map<String, Driver> chosen = new LinkedHashMap<>();
    private Map<Driver, String> available = new EnumMap<>(Driver.class);
    private final Runnable setupFinished = this::refreshStatus;
    private DriverSettings settings;
    private LinearLayout setupPanel;
    private Button setupButton;
    private TextView status;
    private TextView driverPanel;
    private TextView empty;
    private EditText search;
    private CheckBox showSystem;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        settings = new DriverSettings(getContentResolver());
        setContentView(buildLayout());
        SetupService.onFinished = setupFinished;
    }

    @Override
    protected void onDestroy() {
        // A newer copy of this screen may already be listening.
        if (SetupService.onFinished == setupFinished) SetupService.onFinished = null;
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) refreshStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
        load();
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
        setupButton = new Button(this);
        setupButton.setOnClickListener(v -> startSetup());
        setupPanel.addView(setupButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(setupPanel);

        driverPanel = text(13);
        driverPanel.setPadding(dp(20), dp(4), dp(20), dp(8));
        driverPanel.setText("Looking for drivers…");
        root.addView(driverPanel);

        Button download = new Button(this);
        download.setText("Download custom drivers");
        download.setOnClickListener(v -> startActivity(new Intent(this, DownloadsActivity.class)
                .putExtra(DownloadsActivity.EXTRA_GPU, available.get(Driver.NATIVE))));
        root.addView(download, sideMargins());

        search = new EditText(this);
        search.setHint("Search apps");
        search.setSingleLine(true);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { filter(); }
        });
        root.addView(search, sideMargins());

        showSystem = new CheckBox(this);
        showSystem.setText("Show background system apps");
        showSystem.setOnCheckedChangeListener((button, checked) -> filter());
        root.addView(showSystem, sideMargins());

        empty = text(15);
        empty.setText("Loading apps…");
        empty.setPadding(dp(20), dp(24), dp(20), dp(24));
        root.addView(empty);

        ListView list = new ListView(this);
        list.setAdapter(adapter);
        list.setEmptyView(empty);
        list.setOnItemClickListener((parent, view, position, id) -> pickDriver(shownApps.get(position)));
        root.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        return root;
    }

    private LinearLayout.LayoutParams sideMargins() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(dp(16), dp(4), dp(16), dp(4));
        return params;
    }

    private boolean developerOptionsOn() {
        return Settings.Global.getInt(getContentResolver(),
                Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) != 0;
    }

    private void startSetup() {
        if (!developerOptionsOn()) {
            openSettings(new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS));
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
        } else {
            openPairing();
        }
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            openPairing();
        } else {
            // Android stops asking after two refusals, so go to the settings page instead.
            toast("Allow notifications: the code is typed there");
            openSettings(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
        }
    }

    private void openPairing() {
        SetupService.start(this);
        // The extras scroll to Wireless debugging on most phones.
        Bundle arguments = new Bundle();
        arguments.putString(":settings:fragment_args_key", "toggle_adb_wireless");
        openSettings(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .putExtra(":settings:fragment_args_key", "toggle_adb_wireless")
                .putExtra(":settings:show_fragment_args", arguments));
    }

    private void openSettings(Intent intent) {
        try {
            // Its own task, so returning to this app does not show Settings again.
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException e) {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    private boolean hasPermission() {
        return checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void refreshStatus() {
        boolean allowed = hasPermission();
        setupPanel.setVisibility(allowed ? View.GONE : View.VISIBLE);
        if (allowed) {
            status.setText("Tap an app to choose its graphics driver.");
        } else if (!developerOptionsOn()) {
            status.setText("Setup, part 1 of 2 (only once)\n\nOpen About phone and tap Build number "
                    + "7 times. On Xiaomi, Redmi and POCO, tap OS version instead. Then come back here.");
            setupButton.setText("Open About phone");
        } else {
            status.setText("Setup, part 2 of 2 (only once)\n\n1. Connect to Wi-Fi and press Start setup.\n"
                    + "2. Turn on Wireless debugging and tap its name.\n"
                    + "3. Tap Pair device with pairing code.\n"
                    + "4. Pull down the notifications and type the 6 digits in the Driver Switcher one.");
            setupButton.setText("Start setup");
        }
    }

    private void load() {
        new Thread(() -> {
            Map<Driver, String> foundDrivers = new DriverDetector(getPackageManager()).detect();
            List<AppEntry> foundApps = findApps();
            Map<String, Driver> current;
            String error = null;
            try {
                current = settings.readAll();
            } catch (RuntimeException e) {
                current = new LinkedHashMap<>();
                error = "Could not read the driver settings: " + e.getMessage();
            }
            Map<String, Driver> finalCurrent = current;
            String finalError = error;
            // Apps with a chosen driver come first.
            Collections.sort(foundApps, (a, b) -> {
                boolean chosenA = finalCurrent.containsKey(a.packageName);
                boolean chosenB = finalCurrent.containsKey(b.packageName);
                if (chosenA != chosenB) return chosenA ? -1 : 1;
                return a.label.compareToIgnoreCase(b.label);
            });
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                chosen = finalCurrent;
                available = foundDrivers;
                allApps.clear();
                allApps.addAll(foundApps);
                empty.setText("No apps found");
                showDrivers();
                if (finalError != null) status.setText(finalError);
                filter();
            });
        }).start();
    }

    private List<AppEntry> findApps() {
        PackageManager pm = getPackageManager();
        List<AppEntry> apps = new ArrayList<>();
        for (ApplicationInfo info : pm.getInstalledApplications(0)) {
            if (info.packageName.equals(getPackageName())) continue;
            boolean system = (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            boolean opens = pm.getLaunchIntentForPackage(info.packageName) != null;
            apps.add(new AppEntry(info.packageName, info.loadLabel(pm).toString(),
                    info.loadIcon(pm), system && !opens));
        }
        return apps;
    }

    private void showDrivers() {
        StringBuilder lines = new StringBuilder("Drivers on this phone");
        for (Driver driver : Driver.values()) {
            if (driver == Driver.DEFAULT) continue;
            String detail = available.get(driver);
            lines.append(detail == null ? "\n✗ " : "\n✓ ").append(driver.title)
                    .append(": ").append(detail == null ? "not found" : detail);
        }
        driverPanel.setText(lines);
    }

    private void filter() {
        String wanted = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        shownApps.clear();
        for (AppEntry app : allApps) {
            // Apps with a chosen driver always show, so no change stays out of sight.
            if (app.systemOnly && !showSystem.isChecked() && !chosen.containsKey(app.packageName)) {
                continue;
            }
            if (app.label.toLowerCase(Locale.ROOT).contains(wanted)
                    || app.packageName.toLowerCase(Locale.ROOT).contains(wanted)) {
                shownApps.add(app);
            }
        }
        adapter.notifyDataSetChanged();
    }

    private void pickDriver(AppEntry app) {
        if (!hasPermission()) {
            toast("Finish the setup first");
            return;
        }
        List<Driver> choices = new ArrayList<>(available.keySet());
        CharSequence[] names = new CharSequence[choices.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = choices.get(i).title + "\n" + choices.get(i).description;
        }
        int current = choices.indexOf(chosen.getOrDefault(app.packageName, Driver.DEFAULT));
        new AlertDialog.Builder(this)
                .setTitle("Driver for " + app.label)
                .setSingleChoiceItems(names, current, (dialog, which) -> {
                    dialog.dismiss();
                    if (which != current) changeDriver(app, choices.get(which));
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void changeDriver(AppEntry app, Driver driver) {
        try {
            settings.choose(app.packageName, driver);
            chosen = settings.readAll();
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
                .setMessage("Set to " + driver.title
                        + ". If the app is open, tap App info, then Force stop, and open it again.")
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
            row.icon.setImageDrawable(app.icon);
            row.label.setText(app.label);
            row.detail.setText(chosen.getOrDefault(app.packageName, Driver.DEFAULT).title);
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
            words.setPadding(dp(16), 0, 0, 0);
            row.label = text(16);
            row.label.setSingleLine(true);
            row.label.setEllipsize(TextUtils.TruncateAt.END);
            row.detail = text(13);
            row.detail.setAlpha(0.7f);
            words.addView(row.label);
            words.addView(row.detail);
            line.addView(words, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            line.setTag(row);
            return line;
        }
    }

    private TextView text(int sp) {
        TextView view = new TextView(this);
        view.setTextSize(sp);
        TypedArray values = obtainStyledAttributes(new int[] {android.R.attr.textColorPrimary});
        view.setTextColor(values.getColor(0, 0xFF808080));
        values.recycle();
        return view;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
