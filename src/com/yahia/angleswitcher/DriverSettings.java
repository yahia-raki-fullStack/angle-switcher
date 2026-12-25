package com.yahia.angleswitcher;

import android.content.ContentResolver;
import android.provider.Settings;

import java.util.LinkedHashMap;
import java.util.Map;

/** Reads and writes Android's per-app OpenGL driver list. */
final class DriverSettings {
    private static final String PACKAGES = "angle_gl_driver_selection_pkgs";
    private static final String VALUES = "angle_gl_driver_selection_values";
    private static final String ANGLE = "angle";

    private DriverSettings() {}

    /** Package name to driver, in stored order. */
    static Map<String, String> read(ContentResolver resolver) {
        String[] packages = split(Settings.Global.getString(resolver, PACKAGES));
        String[] values = split(Settings.Global.getString(resolver, VALUES));
        Map<String, String> drivers = new LinkedHashMap<>();
        for (int i = 0; i < packages.length; i++) {
            String name = packages[i].trim();
            if (name.isEmpty()) continue;
            drivers.put(name, i < values.length ? values[i].trim() : "default");
        }
        return drivers;
    }

    static boolean usesAngle(Map<String, String> drivers, String packageName) {
        return ANGLE.equals(drivers.get(packageName));
    }

    /** Changes one app and keeps every other entry. Needs WRITE_SECURE_SETTINGS. */
    static void setAngle(ContentResolver resolver, String packageName, boolean enabled) {
        Map<String, String> drivers = read(resolver);
        if (enabled) drivers.put(packageName, ANGLE);
        else drivers.remove(packageName);

        // Android ignores both lists unless they have the same length.
        Settings.Global.putString(resolver, PACKAGES, String.join(",", drivers.keySet()));
        Settings.Global.putString(resolver, VALUES, String.join(",", drivers.values()));
        if (usesAngle(read(resolver), packageName) != enabled) {
            throw new IllegalStateException("Android did not save the change");
        }
    }

    private static String[] split(String list) {
        return list == null || list.isEmpty() ? new String[0] : list.split(",", -1);
    }
}
