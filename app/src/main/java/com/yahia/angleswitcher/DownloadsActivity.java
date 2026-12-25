package com.yahia.angleswitcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.text.InputType;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Lists driver sources and downloads their files to Download/Drivers. */
public final class DownloadsActivity extends Activity {
    static final String EXTRA_GPU = "gpu";
    private static final String SAVED_LINKS = "links";

    private final List<DriverSource> sources = new ArrayList<>();
    private final SourceAdapter adapter = new SourceAdapter();
    private String gpu = "";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setTitle("Custom drivers");
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);
        String name = getIntent().getStringExtra(EXTRA_GPU);
        gpu = name == null ? "" : name;
        setContentView(buildLayout());
        refresh();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private View buildLayout() {
        int side = Math.round(20 * getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        TextView note = new TextView(this);
        note.setText("Your GPU: " + (gpu.isEmpty() ? "unknown" : gpu)
                + "\n\nThese drivers only work in apps that can load their own driver, such as some "
                + "emulators. Download one, then pick the file in that app's driver settings. "
                + "Android can't use them for normal games without root.");
        note.setPadding(side, side / 2, side, side / 2);
        root.addView(note);

        Button add = new Button(this);
        add.setText("Add a link");
        add.setOnClickListener(v -> askForLink());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(side, 0, side, 0);
        root.addView(add, params);

        ListView list = new ListView(this);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> open(sources.get(position)));
        root.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        return root;
    }

    /** The user's own links first, then sources for this GPU, then the rest. */
    private void refresh() {
        sources.clear();
        for (String link : savedLinks()) {
            DriverSource source = DriverSource.fromUser(link);
            if (source != null) sources.add(source);
        }
        for (DriverSource source : DriverSource.BUILT_IN) if (source.fits(gpu)) sources.add(source);
        for (DriverSource source : DriverSource.BUILT_IN) if (!source.fits(gpu)) sources.add(source);
        adapter.notifyDataSetChanged();
    }

    private void askForLink() {
        EditText input = new EditText(this);
        input.setHint("https://github.com/owner/name");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Add a link")
                .setMessage("Paste a GitHub repository, or an https link to a .zip or .so driver file.")
                .setView(input)
                .setPositiveButton("Add", null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.show();
        // Set here so a wrong link keeps the dialog open.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            DriverSource source = DriverSource.fromUser(input.getText().toString());
            if (source == null) {
                input.setError("Not a GitHub repository or driver file link");
                return;
            }
            Set<String> links = savedLinks();
            links.add(source.link);
            saveLinks(links);
            dialog.dismiss();
            refresh();
        });
    }

    private void open(DriverSource source) {
        if (source.repository == null) {
            confirmDownload(source, new GitHubReleases.DriverFile(source.title, source.link, source.link));
            return;
        }
        AlertDialog loading = new AlertDialog.Builder(this)
                .setMessage("Checking GitHub…").setNegativeButton("Cancel", null).show();
        new Thread(() -> {
            List<GitHubReleases.DriverFile> files = new ArrayList<>();
            String error = null;
            try {
                files = GitHubReleases.load(source.repository);
                if (files.isEmpty()) error = "No driver files in this repository's newest releases.";
            } catch (IOException | JSONException e) {
                error = "Could not load the list. " + e.getMessage();
            }
            List<GitHubReleases.DriverFile> found = files;
            String problem = error;
            runOnUiThread(() -> {
                if (isDestroyed() || !loading.isShowing()) return;
                loading.dismiss();
                showFiles(source, found, problem);
            });
        }).start();
    }

    private void showFiles(DriverSource source, List<GitHubReleases.DriverFile> files, String problem) {
        AlertDialog.Builder dialog = new AlertDialog.Builder(this)
                .setTitle(source.title).setNegativeButton("Close", null);
        if (source.addedByUser) dialog.setNeutralButton("Remove link", (d, w) -> remove(source));
        if (problem != null) {
            dialog.setMessage(problem).show();
            return;
        }
        CharSequence[] names = new CharSequence[files.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = files.get(i).name + "\n" + files.get(i).detail + "\n";
        }
        dialog.setItems(names, (d, which) -> confirmDownload(source, files.get(which))).show();
    }

    private void confirmDownload(DriverSource source, GitHubReleases.DriverFile file) {
        String warning = source.gpu.isEmpty() || gpu.isEmpty()
                ? "Check that it is made for your GPU."
                : source.fits(gpu) ? "It is made for your type of GPU."
                : "It is NOT made for your GPU, so it should not work on this phone.";
        AlertDialog.Builder dialog = new AlertDialog.Builder(this)
                .setTitle("Download this driver?")
                .setMessage(file.name + "\n" + file.detail + "\n\n" + warning
                        + " Only download from people you trust.")
                .setPositiveButton("Download", (d, w) -> download(file))
                .setNegativeButton("Cancel", null);
        if (source.addedByUser && source.repository == null) {
            dialog.setNeutralButton("Remove link", (d, w) -> remove(source));
        }
        dialog.show();
    }

    private void download(GitHubReleases.DriverFile file) {
        String safeName = file.name.replaceAll("[^\\w.+-]", "_");
        try {
            getSystemService(DownloadManager.class).enqueue(
                    new DownloadManager.Request(Uri.parse(file.url))
                            .setTitle(file.name)
                            .setNotificationVisibility(
                                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                            .setDestinationInExternalPublicDir(
                                    Environment.DIRECTORY_DOWNLOADS, "Drivers/" + safeName));
            Toast.makeText(this, "Saving to Download/Drivers", Toast.LENGTH_LONG).show();
        } catch (RuntimeException e) {
            Toast.makeText(this, "Download failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void remove(DriverSource source) {
        Set<String> links = savedLinks();
        links.remove(source.link);
        saveLinks(links);
        refresh();
    }

    private Set<String> savedLinks() {
        return new LinkedHashSet<>(preferences().getStringSet(SAVED_LINKS, Set.of()));
    }

    private void saveLinks(Set<String> links) {
        preferences().edit().putStringSet(SAVED_LINKS, links).apply();
    }

    private SharedPreferences preferences() {
        return getSharedPreferences("sources", MODE_PRIVATE);
    }

    private final class SourceAdapter extends BaseAdapter {
        @Override public int getCount() { return sources.size(); }
        @Override public Object getItem(int position) { return sources.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View reused, ViewGroup parent) {
            View view = reused != null ? reused
                    : getLayoutInflater().inflate(android.R.layout.simple_list_item_2, parent, false);
            DriverSource source = sources.get(position);
            String fit = source.addedByUser ? "Your link"
                    : gpu.isEmpty() ? "For " + source.gpu
                    : source.fits(gpu) ? "✓ For your GPU" : "✗ Not for your GPU";
            view.<TextView>findViewById(android.R.id.text1).setText(source.title);
            view.<TextView>findViewById(android.R.id.text2).setText(
                    fit + "\n" + (source.repository == null ? source.link : source.repository));
            return view;
        }
    }
}
