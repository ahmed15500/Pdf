package com.ahmed.paperbat;

import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.HashSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class AppUpdates {
    private static final String PACKAGE = "com.ahmed.paperbat";
    private static final String LATEST = "https://api.github.com/repos/ahmed15500/Pdf/releases/latest";
    private static final String RELEASE_FILES = "https://github.com/ahmed15500/Pdf/releases/download/";
    static final String APK = "Paperbat.apk";
    private static final int INSTALL_PERMISSION = 101;
    private final MainActivity activity;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private long lastCheck = -60_000;
    private boolean resumed;
    private boolean busy;
    private AlertDialog offer;
    private ProgressDialog progress;
    private Release pending;

    private static final class Release {
        final String tag;
        final long version;

        Release(String tag, long version) {
            this.tag = tag;
            this.version = version;
        }

        String url() {
            return RELEASE_FILES + tag + "/" + APK;
        }
    }

    AppUpdates(MainActivity activity) {
        this.activity = activity;
    }

    void onResume() {
        resumed = true;
        long now = SystemClock.elapsedRealtime();
        if (!PACKAGE.equals(activity.getPackageName()) || busy || pending != null
                || offer != null || now - lastCheck < 60_000) {
            return;
        }
        lastCheck = now;
        worker.execute(() -> {
            try {
                Release release = latest();
                if (release != null) {
                    activity.runOnUiThread(() -> offer(release));
                }
            } catch (Exception e) {
                Log.d("Paperbat", "Release check unavailable", e);
            }
        });
    }

    void onPause() {
        resumed = false;
    }

    private Release latest() throws Exception {
        HttpURLConnection connection = connect(LATEST);
        try {
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                return null;
            }
            try (BufferedReader input = new BufferedReader(
                    new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                StringBuilder json = new StringBuilder();
                String line;
                while ((line = input.readLine()) != null) {
                    json.append(line);
                }
                JSONObject data = new JSONObject(json.toString());
                String tag = data.optString("tag_name");
                if (!tag.matches("v[1-9][0-9]*")) {
                    return null;
                }
                long version = Long.parseLong(tag.substring(1));
                PackageInfo app = activity.getPackageManager().getPackageInfo(PACKAGE, 0);
                if (version <= app.getLongVersionCode()) {
                    return null;
                }
                Release release = new Release(tag, version);
                JSONArray assets = data.optJSONArray("assets");
                if (assets != null) {
                    for (int i = 0; i < assets.length(); i++) {
                        JSONObject asset = assets.optJSONObject(i);
                        if (asset != null && APK.equals(asset.optString("name"))
                                && release.url().equals(asset.optString("browser_download_url"))) {
                            return release;
                        }
                    }
                }
                return null;
            }
        } finally {
            connection.disconnect();
        }
    }

    private void offer(Release release) {
        if (!resumed || !alive() || offer != null || pending != null || busy) {
            return;
        }
        offer = new AlertDialog.Builder(activity)
                .setTitle("في تحديث جديد")
                .setMessage("إصدار " + release.tag + " جاهز للتنزيل.")
                .setPositiveButton("حدّث دلوقتي", (dialog, which) -> prepare(release))
                .setNegativeButton("بعدين", null)
                .create();
        offer.setOnDismissListener(dialog -> offer = null);
        offer.show();
    }

    private void prepare(Release release) {
        if (activity.getPackageManager().canRequestPackageInstalls()) {
            download(release);
            return;
        }
        pending = release;
        try {
            Intent settings = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + PACKAGE));
            activity.startActivityForResult(settings, INSTALL_PERMISSION);
        } catch (ActivityNotFoundException e) {
            pending = null;
            activity.toast("افتح إعدادات التثبيت واسمح لـ Paperbat بتثبيت التحديث");
        }
    }

    boolean onActivityResult(int request) {
        if (request != INSTALL_PERMISSION) {
            return false;
        }
        Release release = pending;
        pending = null;
        if (release != null && activity.getPackageManager().canRequestPackageInstalls()) {
            download(release);
        } else if (release != null) {
            activity.toast("التحديث محتاج إذن تثبيت التطبيقات");
        }
        return true;
    }

    private void download(Release release) {
        if (busy || !alive()) {
            return;
        }
        busy = true;
        progress = ProgressDialog.show(activity, "Paperbat", "بننزّل التحديث…", true, false);
        worker.execute(() -> {
            File staged = null;
            HttpURLConnection connection = null;
            try {
                staged = File.createTempFile("paperbat-update-", ".apk", activity.getCacheDir());
                connection = connect(release.url());
                try (InputStream stream = connection.getInputStream()) {
                    Files.copy(stream, staged.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
                if (!matchesRelease(staged, release)) {
                    activity.runOnUiThread(() -> showResult("ملف التحديث أو مفتاح توقيعه مختلف عن النسخة المثبّتة"));
                    return;
                }
                File target = new File(activity.getCacheDir(), APK);
                Files.move(staged.toPath(), target.toPath(),
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                activity.runOnUiThread(() -> showResult(null));
            } catch (Exception e) {
                Log.w("Paperbat", "Could not download the update", e);
                activity.runOnUiThread(() -> showResult("التحديث ما نزلش. جرّب تاني."));
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
                if (staged != null) {
                    staged.delete();
                }
            }
        });
    }

    private boolean matchesRelease(File file, Release release) throws PackageManager.NameNotFoundException {
        PackageManager packages = activity.getPackageManager();
        int flags = PackageManager.GET_SIGNING_CERTIFICATES;
        PackageInfo installed = packages.getPackageInfo(PACKAGE, flags);
        PackageInfo archive = packages.getPackageArchiveInfo(file.getAbsolutePath(), flags);
        if (archive == null || !PACKAGE.equals(archive.packageName)
                || archive.getLongVersionCode() != release.version || archive.signingInfo == null
                || installed.signingInfo == null) {
            return false;
        }
        Signature[] expected = installed.signingInfo.getApkContentsSigners();
        Signature[] actual = archive.signingInfo.getApkContentsSigners();
        return expected != null && actual != null && expected.length > 0
                && new HashSet<>(Arrays.asList(expected)).equals(new HashSet<>(Arrays.asList(actual)));
    }

    private void showResult(String error) {
        if (!alive()) {
            return;
        }
        busy = false;
        progress.dismiss();
        progress = null;
        if (error != null) {
            activity.toast(error);
            return;
        }
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(Uri.parse("content://" + PACKAGE + ".apk/" + APK),
                "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            activity.startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException e) {
            activity.toast("مش قادر أفتح شاشة تثبيت التحديث");
        }
    }

    private HttpURLConnection connect(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(8_000);
        connection.setReadTimeout(10_000);
        return connection;
    }

    private boolean alive() {
        return !activity.isFinishing() && !activity.isDestroyed();
    }

    void destroy() {
        worker.shutdown();
        if (progress != null) {
            progress.dismiss();
        }
        if (offer != null) {
            offer.dismiss();
        }
    }
}
