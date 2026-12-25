package com.yahia.angleswitcher;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Reads the driver files in a repository's newest releases. Call it off the main thread. */
final class GitHubReleases {
    static final class DriverFile {
        final String name;
        final String url;
        final String detail;

        DriverFile(String name, String url, String detail) {
            this.name = name;
            this.url = url;
            this.detail = detail;
        }
    }

    private GitHubReleases() {}

    static List<DriverFile> load(String repository) throws IOException, JSONException {
        JSONArray releases = new JSONArray(
                get("https://api.github.com/repos/" + repository + "/releases?per_page=8"));
        List<DriverFile> files = new ArrayList<>();
        for (int i = 0; i < releases.length(); i++) {
            JSONObject release = releases.getJSONObject(i);
            String published = release.optString("published_at");
            String date = published.length() >= 10 ? published.substring(0, 10) : "";
            JSONArray assets = release.getJSONArray("assets");
            for (int j = 0; j < assets.length(); j++) {
                JSONObject asset = assets.getJSONObject(j);
                String name = asset.getString("name");
                if (!DriverSource.isDriverFile(name)) continue;
                files.add(new DriverFile(name, asset.getString("browser_download_url"),
                        String.format("%s · %.1f MB%s", date, asset.getLong("size") / 1e6,
                                release.optBoolean("prerelease") ? " · test version" : "")));
            }
        }
        return files;
    }

    private static String get(String address) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(15000);
        connection.setRequestProperty("Accept", "application/vnd.github+json");
        connection.setRequestProperty("User-Agent", "DriverSwitcher");
        try {
            int code = connection.getResponseCode();
            if (code == 404) throw new IOException("GitHub could not find this repository.");
            if (code == 403 || code == 429) {
                throw new IOException("GitHub's hourly limit was reached. Try again later.");
            }
            if (code != 200) throw new IOException("GitHub answered with error " + code + ".");
            try (InputStream in = connection.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[16384];
                for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            connection.disconnect();
        }
    }
}
