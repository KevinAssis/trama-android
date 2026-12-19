package dev.trama.ime;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

final class ReleaseUpdates {
    private static final long CHECK_INTERVAL = 6 * 60 * 60 * 1_000L;
    private static final long RETRY_INTERVAL = 15 * 60 * 1_000L;
    private static final int MAX_RESPONSE = 256 * 1024;
    private static ReleaseUpdates instance;

    static ReleaseUpdates get(Context context) {
        if (instance == null) instance = new ReleaseUpdates(context.getApplicationContext());
        return instance;
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private final Set<Runnable> observers = new LinkedHashSet<>();
    private final String installed;
    private long nextCheck;
    private boolean checking;
    private UpdateRelease available;

    private ReleaseUpdates(Context context) {
        String version;
        try {
            version = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException error) {
            version = null;
        }
        installed = version;
    }

    UpdateRelease available() { return available; }
    void observe(Runnable observer) { observers.add(observer); }
    void removeObserver(Runnable observer) { observers.remove(observer); }

    void check() {
        if (installed == null || checking || SystemClock.elapsedRealtime() < nextCheck) return;
        checking = true;
        network.execute(() -> {
            try {
                UpdateRelease result = fetchLatest(installed);
                main.post(() -> complete(result, CHECK_INTERVAL));
            } catch (IOException | JSONException | SecurityException error) {
                main.post(() -> complete(null, RETRY_INTERVAL));
            }
        });
    }

    private void complete(UpdateRelease result, long interval) {
        checking = false;
        nextCheck = SystemClock.elapsedRealtime() + interval;
        UpdateRelease previous = available;
        available = result;
        if (previous == null ? result == null : result != null && previous.version.equals(result.version)) return;
        for (Runnable observer : new ArrayList<>(observers)) observer.run();
    }

    static void openDownload(Context context, UpdateRelease release) {
        Intent download = new Intent(Intent.ACTION_VIEW, Uri.parse(release.downloadUrl))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(download);
        } catch (ActivityNotFoundException error) {
            Toast.makeText(context, "Nenhum navegador disponível para baixar o APK", Toast.LENGTH_SHORT).show();
        }
    }

    private static UpdateRelease fetchLatest(String installed) throws IOException, JSONException {
        URL url = new URL("https://api.github.com/repos/" + UpdateRelease.REPOSITORY + "/releases/latest");
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(6_000);
        connection.setReadTimeout(6_000);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("Accept", "application/vnd.github+json");
        connection.setRequestProperty("User-Agent", "Trama");
        try {
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK)
                throw new IOException("Release indisponível");
            try (BufferedReader input = new BufferedReader(
                    new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                StringBuilder response = new StringBuilder();
                char[] chunk = new char[8192];
                for (int count; (count = input.read(chunk)) != -1;) {
                    if (response.length() + count > MAX_RESPONSE) throw new IOException("Resposta grande demais");
                    response.append(chunk, 0, count);
                }
                JSONObject release = new JSONObject(response.toString());
                if (release.getBoolean("draft") || release.getBoolean("prerelease")) return null;
                String tag = release.getString("tag_name");
                JSONArray assets = release.getJSONArray("assets");
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject asset = assets.getJSONObject(i);
                    if (!"uploaded".equals(asset.optString("state"))) continue;
                    UpdateRelease update = UpdateRelease.newer(installed, tag,
                        asset.optString("name"), asset.optString("browser_download_url"));
                    if (update != null) return update;
                }
                return null;
            }
        } finally {
            connection.disconnect();
        }
    }
}
