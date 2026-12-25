package com.yahia.angleswitcher;

import android.content.ContentResolver;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Reads and writes Android's per-app driver lists. Writing needs WRITE_SECURE_SETTINGS. */
final class DriverSettings {
    private static final String GL_PACKAGES = "angle_gl_driver_selection_pkgs";
    private static final String GL_VALUES = "angle_gl_driver_selection_values";
    private static final String UPDATED_APPS = "updatable_driver_production_opt_in_apps";
    private static final String PRERELEASE_APPS = "updatable_driver_prerelease_opt_in_apps";

    private final ContentResolver resolver;

    DriverSettings(ContentResolver resolver) {
        this.resolver = resolver;
    }

    /** Apps that have a driver chosen. Every other app is on DEFAULT. */
    Map<String, Driver> readAll() {
        Map<String, Driver> chosen = new LinkedHashMap<>();
        for (String app : readList(UPDATED_APPS)) chosen.put(app, Driver.UPDATED);
        for (String app : readList(PRERELEASE_APPS)) chosen.put(app, Driver.PRERELEASE);
        for (Map.Entry<String, String> entry : readGlDrivers().entrySet()) {
            if ("angle".equals(entry.getValue())) chosen.put(entry.getKey(), Driver.ANGLE);
            else if ("native".equals(entry.getValue())) chosen.put(entry.getKey(), Driver.NATIVE);
        }
        return chosen;
    }

    /** Changes one app and keeps the entries of every other app. */
    void choose(String app, Driver driver) {
        Map<String, String> glDrivers = readGlDrivers();
        glDrivers.remove(app);
        if (driver == Driver.ANGLE) glDrivers.put(app, "angle");
        if (driver == Driver.NATIVE) glDrivers.put(app, "native");
        // Android ignores both lists unless they have the same length.
        write(GL_PACKAGES, String.join(",", glDrivers.keySet()));
        write(GL_VALUES, String.join(",", glDrivers.values()));

        updateMembership(UPDATED_APPS, app, driver == Driver.UPDATED);
        updateMembership(PRERELEASE_APPS, app, driver == Driver.PRERELEASE);

        if (readAll().getOrDefault(app, Driver.DEFAULT) != driver) {
            throw new IllegalStateException("Android did not save the change");
        }
    }

    private Map<String, String> readGlDrivers() {
        String[] packages = split(Settings.Global.getString(resolver, GL_PACKAGES));
        String[] values = split(Settings.Global.getString(resolver, GL_VALUES));
        Map<String, String> drivers = new LinkedHashMap<>();
        for (int i = 0; i < packages.length; i++) {
            String name = packages[i].trim();
            if (!name.isEmpty()) {
                drivers.put(name, i < values.length ? values[i].trim() : "default");
            }
        }
        return drivers;
    }

    private void updateMembership(String key, String app, boolean member) {
        Set<String> apps = new LinkedHashSet<>(readList(key));
        boolean changed = member ? apps.add(app) : apps.remove(app);
        if (changed) write(key, String.join(",", apps));
    }

    private List<String> readList(String key) {
        List<String> apps = new ArrayList<>();
        for (String app : split(Settings.Global.getString(resolver, key))) {
            if (!app.trim().isEmpty()) apps.add(app.trim());
        }
        return apps;
    }

    private void write(String key, String value) {
        Settings.Global.putString(resolver, key, value);
    }

    private static String[] split(String list) {
        return list == null || list.isEmpty() ? new String[0] : list.split(",", -1);
    }
}
