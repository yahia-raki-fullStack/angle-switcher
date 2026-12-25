package com.yahia.angleswitcher;

import android.net.Uri;

import java.util.List;
import java.util.Locale;

/** A place to download drivers from: a GitHub repository, or a direct link to one file. */
final class DriverSource {
    /** Checked on GitHub on 2026-12-25. */
    static final List<DriverSource> BUILT_IN = List.of(
            repository("wonderkast02/panvk-g720-kbase-csf", "PanVK for Mali-G720 (experimental)", "Mali-G720"),
            repository("zenithblue-oss/panvk-kbase-android", "PanVK for most Mali GPUs", "Mali"),
            repository("FristOneRR/FristOneRR-Panvk-Driver", "PanVK for Mali-G57", "Mali-G57"),
            repository("K11MCH1/AdrenoToolsDrivers", "Qualcomm and Turnip for Adreno", "Adreno"),
            repository("StevenMXZ/Adreno-Tools-Drivers", "Turnip for Adreno", "Adreno"),
            repository("The412Banner/Banners-Turnip", "Newest Turnip test builds for Adreno", "Adreno"));

    final String title;
    /** Text the GPU name must contain, or empty when unknown. */
    final String gpu;
    /** "owner/name", or null for a direct file link. */
    final String repository;
    final String link;
    final boolean addedByUser;

    private DriverSource(String title, String gpu, String repository, String link, boolean addedByUser) {
        this.title = title;
        this.gpu = gpu;
        this.repository = repository;
        this.link = link;
        this.addedByUser = addedByUser;
    }

    private static DriverSource repository(String repository, String title, String gpu) {
        return new DriverSource(title, gpu, repository, "https://github.com/" + repository, false);
    }

    /** Accepts a GitHub repository, "owner/name", or an https link to a driver file. Null if neither. */
    static DriverSource fromUser(String input) {
        String text = input.trim();
        if (text.matches("[\\w.-]+/[\\w.-]+")) text = "https://github.com/" + text;
        if (text.startsWith("github.com/")) text = "https://" + text;
        Uri uri = Uri.parse(text);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) return null;

        String fileName = uri.getLastPathSegment();
        if (fileName != null && isDriverFile(fileName)) {
            return new DriverSource(fileName, "", null, text, true);
        }
        List<String> path = uri.getPathSegments();
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if ((host.equals("github.com") || host.equals("www.github.com")) && path.size() >= 2) {
            String repository = path.get(0) + "/" + path.get(1).replaceAll("\\.git$", "");
            if (!repository.matches("[\\w.-]+/[\\w.-]+")) return null;
            return new DriverSource(repository, "", repository, "https://github.com/" + repository, true);
        }
        return null;
    }

    static boolean isDriverFile(String name) {
        return name.toLowerCase(Locale.ROOT).matches(".*\\.(zip|so|wcp|tzst|7z)");
    }

    boolean fits(String gpuName) {
        return !gpu.isEmpty()
                && gpuName.toLowerCase(Locale.ROOT).contains(gpu.toLowerCase(Locale.ROOT));
    }
}
