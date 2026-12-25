package com.yahia.angleswitcher;

import android.content.pm.FeatureInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.EnumMap;
import java.util.Map;

/** Finds which graphics drivers are present. Call it off the main thread. */
final class DriverDetector {
    private final PackageManager packages;

    DriverDetector(PackageManager packages) {
        this.packages = packages;
    }

    /** Drivers present on this phone, with a short detail for each. */
    Map<Driver, String> detect() {
        Map<Driver, String> found = new EnumMap<>(Driver.class);
        found.put(Driver.DEFAULT, Driver.DEFAULT.description);
        found.put(Driver.NATIVE, openGlDriver());

        String angle = packageVersion("com.android.angle");
        if (angle != null) {
            found.put(Driver.ANGLE, "Version " + angle + ", on " + vulkanVersion());
        } else if (new File("/system/lib64/libEGL_angle.so").exists()) {
            found.put(Driver.ANGLE, "Built into Android, on " + vulkanVersion());
        }
        addPackagedDriver(found, Driver.UPDATED, "ro.gfx.driver.0");
        addPackagedDriver(found, Driver.PRERELEASE, "ro.gfx.driver.1");
        return found;
    }

    private void addPackagedDriver(Map<Driver, String> found, Driver driver, String property) {
        String name = systemProperty(property);
        String version = name.isEmpty() ? null : packageVersion(name);
        if (version != null) found.put(driver, name + " " + version);
    }

    private String packageVersion(String name) {
        try {
            PackageInfo info = packages.getPackageInfo(name, 0);
            return info.versionName == null ? "unknown" : info.versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    private String vulkanVersion() {
        for (FeatureInfo feature : packages.getSystemAvailableFeatures()) {
            if (PackageManager.FEATURE_VULKAN_HARDWARE_VERSION.equals(feature.name)) {
                return "Vulkan " + (feature.version >> 22) + "." + ((feature.version >> 12) & 0x3ff);
            }
        }
        return "Vulkan";
    }

    /** Opens a tiny off-screen OpenGL context and asks the driver for its name. */
    private static String openGlDriver() {
        String unknown = "Built-in OpenGL driver";
        EGLDisplay display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] version = new int[2];
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) return unknown;

        EGLConfig[] configs = new EGLConfig[1];
        int[] count = new int[1];
        int[] wanted = {EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE};
        if (!EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, count, 0) || count[0] == 0) {
            return unknown;
        }
        EGLContext context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                new int[] {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
        EGLSurface surface = EGL14.eglCreatePbufferSurface(display, configs[0],
                new int[] {EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0);
        try {
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) return unknown;
            String renderer = GLES20.glGetString(GLES20.GL_RENDERER);
            return renderer == null ? unknown : renderer;
        } finally {
            // The display is shared with Android's own drawing, so it is not terminated here.
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_CONTEXT);
            EGL14.eglDestroySurface(display, surface);
            EGL14.eglDestroyContext(display, context);
            EGL14.eglReleaseThread();
        }
    }

    private static String systemProperty(String name) {
        try {
            Process process = new ProcessBuilder("getprop", name).start();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream()))) {
                String line = reader.readLine();
                return line == null ? "" : line.trim();
            }
        } catch (IOException e) {
            return "";
        }
    }
}
