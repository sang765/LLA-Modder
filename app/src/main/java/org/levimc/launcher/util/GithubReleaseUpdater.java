package org.levimc.launcher.util;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.SigningInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.util.Log;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.core.content.FileProvider;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.json.JSONArray;
import org.json.JSONObject;
import org.levimc.launcher.R;
import org.levimc.launcher.core.packages.PackageService;
import org.levimc.launcher.core.packages.engine.SemVer;
import org.levimc.launcher.settings.FeatureSettings;
import org.levimc.launcher.ui.activities.UpdateDetailsActivity;
import org.levimc.launcher.ui.activities.UpdateInstallActivity;
import java.io.File;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipFile;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import rikka.shizuku.Shizuku;

public class GithubReleaseUpdater {
    private static final String TAG = "GithubReleaseUpdater";
    private static final String GITHUB_RELEASES_API = "https://api.github.com/repos/%s/%s/releases";
    private static final String APK_ASSET_KEYWORD = ".apk";
    private static final String LLAM_ASSET_PREFIX = "LLAM-";
    /**
     * The GitHub proxies the release list and the APK are fetched through when GitHub cannot be reached, as the
     * desktop's update.go does: tried after GitHub, or before it when mirroring (mainland China).
     */
    static final String[] RELEASE_API_PROXIES = {
            "https://ghproxy.vip/", "https://cdn.gh-proxy.org/", "https://v4.gh-proxy.org/", "https://v6.gh-proxy.org/",
            "https://gh-proxy.org/"};
    private final Activity activity;
    private final String owner;
    private final String repo;
    private final OkHttpClient client = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build();
    private ActivityResultLauncher<Intent> permissionResultLauncher;
    private static final AtomicBoolean UPDATE_FLOW_ACTIVE = new AtomicBoolean(false);
    private final AtomicBoolean DOWNLOAD_ACTIVE = new AtomicBoolean(false);
    private volatile long downloadId = -1L;
    private static final long PROGRESS_INTERVAL_MS = 250;

    public interface DownloadListener {
        void onProgress(long downloaded, long total);

        void onComplete(File apkFile);

        void onError(String message);
    }

    public GithubReleaseUpdater(Activity activity, String owner, String repo,
                                ActivityResultLauncher<Intent> permissionResultLauncher) {
        this.activity = activity;
        this.owner = owner;
        this.repo = repo;
        this.permissionResultLauncher = permissionResultLauncher;
    }

    /** Compares two versions ("v1.2.3", "1.2.3-beta.1") by SemVer precedence; numeric dotted versions otherwise. */
    public static int compareVersion(String a, String b) {
        a = a.startsWith("v") ? a.substring(1) : a;
        b = b.startsWith("v") ? b.substring(1) : b;
        SemVer x = SemVer.parse(a), y = SemVer.parse(b);
        if (x != null && y != null) return Integer.signum(x.compareTo(y));
        String[] p = a.split("[.-]");
        String[] q = b.split("[.-]");
        int len = Math.max(p.length, q.length);
        for (int i = 0; i < len; i++) {
            int vi = i < p.length ? leadingNumber(p[i]) : 0;
            int vj = i < q.length ? leadingNumber(q[i]) : 0;
            if (vi != vj) return vi > vj ? 1 : -1;
        }
        return 0;
    }

    private static int leadingNumber(String s) {
        int n = 0;
        for (int i = 0; i < s.length() && Character.isDigit(s.charAt(i)) && n < 100_000_000; i++) n = n * 10 + (s.charAt(i) - '0');
        return n;
    }

    /** Whether updates include prereleases: the beta setting is on, or this build is itself a prerelease. */
    static boolean acceptBeta(boolean betaSetting, String localVersion) {
        if (betaSetting) return true;
        String v = localVersion == null ? "" : localVersion.startsWith("v") ? localVersion.substring(1) : localVersion;
        SemVer local = SemVer.parse(v);
        return local != null && local.isPrerelease();
    }

    /** The URLs of the release list, GitHub first or (when mirroring) last. */
    static List<String> releaseApiUrls(String api, boolean mirror) {
        List<String> urls = new ArrayList<>();
        urls.add(api);
        for (String p : RELEASE_API_PROXIES) urls.add(p + api);
        if (mirror) Collections.reverse(urls);
        return urls;
    }

    /** The URLs of a release asset: GitHub, then the proxies; the proxies first when mirroring. */
    static List<String> downloadUrls(String url, boolean mirror) {
        List<String> urls = new ArrayList<>();
        if (!url.startsWith("https://github.com/")) return Collections.singletonList(url);
        for (String p : new String[] {"https://gh-proxy.org/", "https://v4.gh-proxy.org/", "https://v6.gh-proxy.org/",
                "https://gh.bibk.top/"}) {
            urls.add(p + url);
        }
        if (mirror) urls.add(url);
        else urls.add(0, url);
        return urls;
    }

    /** A release to update to: its tag and the download URL of its APK. */
    static final class Release {
        final String version, title, notes, apkUrl;
        final long apkSize;

        Release(String version, String title, String notes, String apkUrl, long apkSize) {
            this.version = version;
            this.title = title;
            this.notes = notes;
            this.apkUrl = apkUrl;
            this.apkSize = apkSize;
        }
    }

    /**
     * The newest release of the list (newest first, as GitHub lists them) newer than {@code localVersion} that has an
     * APK, skipping prereleases unless {@code acceptBeta}; null when none.
     */
    static Release select(JsonArray releases, String localVersion, boolean acceptBeta) {
        for (JsonElement e : releases) {
            if (!e.isJsonObject()) continue;
            JsonObject r = e.getAsJsonObject();
            if (r.has("draft") && r.get("draft").getAsBoolean()) continue;
            if (r.has("prerelease") && r.get("prerelease").getAsBoolean() && !acceptBeta) continue;
            if (!r.has("tag_name") || !r.get("tag_name").isJsonPrimitive()) continue;
            String tag = r.get("tag_name").getAsString();
            String apk = null;
            long apkSize = -1L;
            if (r.get("assets") instanceof JsonArray) {
                for (JsonElement a : r.getAsJsonArray("assets")) {
                    JsonObject asset = a.isJsonObject() ? a.getAsJsonObject() : null;
                    if (asset != null && asset.has("name")
                            && asset.get("name").getAsString().startsWith(LLAM_ASSET_PREFIX)
                            && asset.get("name").getAsString().endsWith(APK_ASSET_KEYWORD)
                            && asset.has("browser_download_url")) {
                        apk = asset.get("browser_download_url").getAsString();
                        apkSize = asset.has("size") && asset.get("size").isJsonPrimitive() ? asset.get("size").getAsLong() : -1L;
                        break;
                    }
                }
            }
            if (apk == null) continue;
            try {
                String title = r.has("name") && r.get("name").isJsonPrimitive() ? r.get("name").getAsString() : tag;
                String notes = r.has("body") && r.get("body").isJsonPrimitive() ? r.get("body").getAsString() : "";
                if (compareVersion(tag, localVersion) > 0) return new Release(tag, title, notes, apk, apkSize);
            } catch (RuntimeException ignored) {
            }
        }
        return null;
    }

    static Release selectLlamMigration(JsonArray releases, String[] supportedAbis) {
        for (JsonElement element : releases) {
            if (!element.isJsonObject()) continue;
            JsonObject release = element.getAsJsonObject();
            if (release.has("draft") && release.get("draft").getAsBoolean()) continue;
            if (release.has("prerelease") && release.get("prerelease").getAsBoolean()) continue;
            if (!release.has("tag_name") || !release.get("tag_name").isJsonPrimitive()) continue;
            JsonObject bestAsset = null;
            int bestScore = -1;
            if (release.get("assets") instanceof JsonArray) {
                for (JsonElement assetElement : release.getAsJsonArray("assets")) {
                    if (!assetElement.isJsonObject()) continue;
                    JsonObject asset = assetElement.getAsJsonObject();
                    if (!asset.has("name") || !asset.has("browser_download_url")) continue;
                    String name = asset.get("name").getAsString();
                    if (!name.startsWith(LLAM_ASSET_PREFIX) || !name.endsWith(APK_ASSET_KEYWORD)) continue;
                    int score = 1;
                    String[] abis = supportedAbis == null ? new String[0] : supportedAbis;
                    for (int i = 0; i < abis.length; i++) {
                        if (abis[i] != null && name.contains(abis[i])) {
                            score = 100 - i;
                            break;
                        }
                    }
                    if (score == 1 && name.contains("universal")) score = 2;
                    if (score > bestScore) {
                        bestScore = score;
                        bestAsset = asset;
                    }
                }
            }
            if (bestAsset == null) continue;
            try {
                String tag = release.get("tag_name").getAsString();
                String title = release.has("name") && release.get("name").isJsonPrimitive()
                        ? release.get("name").getAsString() : tag;
                String notes = release.has("body") && release.get("body").isJsonPrimitive()
                        ? release.get("body").getAsString() : "";
                String apk = bestAsset.get("browser_download_url").getAsString();
                long size = bestAsset.has("size") && bestAsset.get("size").isJsonPrimitive()
                        ? bestAsset.get("size").getAsLong() : -1L;
                return new Release(tag, title, notes, apk, size);
            } catch (RuntimeException ignored) {
            }
        }
        return null;
    }

    private String localVersion() throws PackageManager.NameNotFoundException {
        return activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName;
    }

    private JsonArray fetchReleaseList() throws IOException {
        IOException last = null;
        for (String url : releaseApiUrls(String.format(GITHUB_RELEASES_API, owner, repo), PackageService.mirrorEnabled())) {
            try (Response response = client.newCall(new Request.Builder().url(url + "?per_page=30").build()).execute()) {
                if (!response.isSuccessful()) {
                    last = new IOException("HTTP " + response.code() + " from " + url);
                    continue;
                }
                JsonElement json = JsonParser.parseString(response.body().string());
                if (!json.isJsonArray() || json.getAsJsonArray().size() == 0) {
                    last = new IOException("no release list from " + url);
                    continue;
                }
                return json.getAsJsonArray();
            } catch (IOException | RuntimeException e) {
                last = e instanceof IOException ? (IOException) e : new IOException(e.getMessage(), e);
                Log.w(TAG, "Release list from " + url + " failed: " + e.getMessage());
            }
        }
        throw last != null ? last : new IOException("no release list");
    }

    private Release fetch(String localVersion) throws IOException {
        boolean beta = acceptBeta(FeatureSettings.getInstance().isBetaUpdatesEnabled(), localVersion);
        return select(fetchReleaseList(), localVersion, beta);
    }

    Release fetchLlamMigrationRelease() throws IOException {
        return selectLlamMigration(fetchReleaseList(), Build.SUPPORTED_ABIS);
    }

    public void checkUpdate() {
        new Thread(() -> {
            try {
                String localVersion = localVersion();
                Release r = fetch(localVersion);
                if (r != null) {
                    openUpdateDetails(r.title, r.notes, r.apkUrl, r.apkSize, false);
                } else {
                    activity.runOnUiThread(() ->
                            Toast.makeText(activity, activity.getString(R.string.already_latest_version, localVersion), Toast.LENGTH_SHORT).show());
                }
            } catch (Exception e) {
                Log.e(TAG, "Update check failed: " + e.getMessage());
                activity.runOnUiThread(() ->
                        Toast.makeText(activity, activity.getString(R.string.update_failed, e.getMessage()), Toast.LENGTH_SHORT).show());
            }
        }, "update-check").start();
    }

    public void checkUpdateOnLaunch() {
        new Thread(() -> {
            try {
                String localVersion = localVersion();
                Release r = fetch(localVersion);
                if (r == null) return;
                openUpdateDetails(r.title, r.notes, r.apkUrl, r.apkSize, true);
            } catch (Exception e) {
                Log.e(TAG, "Update check failed: " + e.getMessage());
            }
        }, "update-check").start();
    }

    public static void releaseUpdateFlow() {
        UPDATE_FLOW_ACTIVE.set(false);
    }

    public void cancelDownload() {
        long id = downloadId;
        downloadId = -1L;
        if (id != -1L) {
            DownloadManager dm = (DownloadManager) activity.getSystemService(Context.DOWNLOAD_SERVICE);
            if (dm != null) dm.remove(id);
        }
        DOWNLOAD_ACTIVE.set(false);
    }

    public void downloadAndInstall(String url, String releaseTitle, DownloadListener listener) {
        downloadAndInstall(url, releaseTitle, null, listener);
    }

    public void downloadAndInstall(String url, String releaseTitle, String expectedPackage,
                                   DownloadListener listener) {
        if (!DOWNLOAD_ACTIVE.compareAndSet(false, true)) {
            notifyListener(listener, () -> listener.onError(activity.getString(R.string.update_check_in_progress)));
            return;
        }
        String fileName = activity.getString(R.string.app_name) + "-" + sanitizeFileName(releaseTitle) + ".apk";
        File downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        File apkFile = new File(downloadsDir, fileName);
        if (isValidApk(apkFile)) {
            installFromCache(apkFile, expectedPackage, listener);
            return;
        }
        if (apkFile.exists()) apkFile.delete();
        DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
        request.setTitle(fileName);
        request.setMimeType("application/vnd.android.package-archive");
        request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
        DownloadManager dm = (DownloadManager) activity.getSystemService(Context.DOWNLOAD_SERVICE);
        if (dm == null) {
            DOWNLOAD_ACTIVE.set(false);
            notifyListener(listener, () -> listener.onError("no download service"));
            return;
        }
        downloadId = dm.enqueue(request);
        long id = downloadId;
        new Thread(() -> pollDownload(dm, id, listener, apkFile, expectedPackage)).start();
    }

    private void pollDownload(DownloadManager dm, long id, DownloadListener listener, File apkFile,
                              String expectedPackage) {
        while (true) {
            try {
                Thread.sleep(PROGRESS_INTERVAL_MS);
            } catch (InterruptedException e) {
                cancelDownload();
                return;
            }
            Cursor cursor = dm.query(new DownloadManager.Query().setFilterById(id));
            if (cursor == null) {
                cancelDownload();
                return;
            }
            int status = -1;
            long bytes = 0;
            long total = -1;
            try {
                if (cursor.moveToFirst()) {
                    int statusIndex = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS);
                    int bytesIndex = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR);
                    int totalIndex = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES);
                    if (statusIndex >= 0) status = cursor.getInt(statusIndex);
                    if (bytesIndex >= 0) bytes = cursor.getLong(bytesIndex);
                    if (totalIndex >= 0) total = cursor.getLong(totalIndex);
                }
            } finally {
                cursor.close();
            }
            final int currentStatus = status;
            final long progressBytes = bytes;
            final long totalBytes = total;
            notifyListener(listener, () -> listener.onProgress(progressBytes, totalBytes));
            if (currentStatus == DownloadManager.STATUS_SUCCESSFUL) {
                downloadId = -1L;
                DOWNLOAD_ACTIVE.set(false);
                String verificationError = verifyDownloadedApk(apkFile, expectedPackage);
                if (verificationError != null) {
                    apkFile.delete();
                    notifyListener(listener, () -> listener.onError(verificationError));
                    return;
                }
                if (listener != null) safeRunUi(() -> listener.onComplete(apkFile));
                try {
                    installApk(apkFile, true);
                } catch (Exception installError) {
                    activity.runOnUiThread(() -> {
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        Toast.makeText(activity, activity.getString(R.string.install_failed, installError.getMessage()), Toast.LENGTH_LONG).show();
                    });
                }
                return;
            }
            if (currentStatus == DownloadManager.STATUS_FAILED || currentStatus < 0) {
                cancelDownload();
                notifyListener(listener, () -> listener.onError("download failed, status " + currentStatus));
                return;
            }
        }
    }

    private void installFromCache(File apkFile, String expectedPackage, DownloadListener listener) {
        DOWNLOAD_ACTIVE.set(false);
        String verificationError = verifyDownloadedApk(apkFile, expectedPackage);
        if (verificationError != null) {
            apkFile.delete();
            notifyListener(listener, () -> listener.onError(verificationError));
            return;
        }
        if (listener != null) safeRunUi(() -> listener.onComplete(apkFile));
        try {
            installApk(apkFile, true);
        } catch (Exception installError) {
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                Toast.makeText(activity, activity.getString(R.string.install_failed, installError.getMessage()), Toast.LENGTH_LONG).show();
            });
        }
    }

    private String verifyDownloadedApk(File apkFile, String expectedPackage) {
        PackageManager manager = activity.getPackageManager();
        String target = expectedPackage == null ? activity.getPackageName() : expectedPackage;
        PackageInfo archive = manager.getPackageArchiveInfo(apkFile.getAbsolutePath(),
                PackageManager.GET_SIGNING_CERTIFICATES);
        if (archive == null || !target.equals(archive.packageName)) {
            return activity.getString(R.string.update_apk_verification_failed);
        }
        try {
            PackageInfo installed = manager.getPackageInfo(activity.getPackageName(),
                    PackageManager.GET_SIGNING_CERTIFICATES);
            if (archive.longVersionCode < installed.longVersionCode) {
                return activity.getString(R.string.update_apk_outdated);
            }
            Set<String> archiveSigners = signerDigests(archive.signingInfo);
            Set<String> installedSigners = signerDigests(installed.signingInfo);
            if (archiveSigners.isEmpty() || installedSigners.isEmpty()
                    || !archiveSigners.equals(installedSigners)) {
                return activity.getString(R.string.update_apk_signature_mismatch);
            }
        } catch (PackageManager.NameNotFoundException | RuntimeException error) {
            return activity.getString(R.string.update_apk_verification_failed);
        }
        return null;
    }

    private static Set<String> signerDigests(SigningInfo info) {
        Set<String> result = new HashSet<>();
        if (info == null) return result;
        android.content.pm.Signature[] signatures = info.getApkContentsSigners();
        if (signatures == null) return result;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (android.content.pm.Signature signature : signatures) {
                if (signature == null) continue;
                StringBuilder value = new StringBuilder();
                for (byte part : digest.digest(signature.toByteArray())) value.append(String.format("%02x", part));
                result.add(value.toString());
            }
        } catch (Exception error) {
            return new HashSet<>();
        }
        return result;
    }

    private static boolean isValidApk(File file) {
        if (file == null || !file.exists() || file.length() <= 0) return false;
        try {
            try (ZipFile zip = new ZipFile(file)) {
                return zip.getEntry("AndroidManifest.xml") != null;
            }
        } catch (Exception e) {
            return false;
        }
    }

    private static String sanitizeFileName(String releaseTitle) {
        String name = releaseTitle == null ? "" : releaseTitle.trim();
        return name.replaceAll("[\\\\/:*?\"<>|]", "");
    }

    private void notifyListener(DownloadListener listener, Runnable action) {
        if (listener == null) return;
        safeRunUi(action);
    }

    private void safeRunUi(Runnable action) {
        activity.runOnUiThread(() -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            action.run();
        });
    }

    private static JSONObject pickApkAsset(JSONArray assets) {
        JSONObject fallback = null;
        JSONObject universal = null;
        String[] supportedAbis = Build.SUPPORTED_ABIS;
        String deviceAbi = supportedAbis.length == 0 ? "" : supportedAbis[0];
        for (int i = 0; i < assets.length(); i++) {
            try {
                JSONObject asset = assets.getJSONObject(i);
                String name = asset.getString("name");
                if (!name.endsWith(APK_ASSET_KEYWORD)) continue;
                if (fallback == null) fallback = asset;
                if (name.contains("universal")) universal = asset;
                if (!deviceAbi.isEmpty() && name.contains(deviceAbi)) return asset;
            } catch (Exception e) {
                Log.e(TAG, "Asset parse error: " + e.getMessage());
            }
        }
        return universal != null ? universal : fallback;
    }

    private void openUpdateDetails(String releaseTitle, String releaseNotes,
                                    String downloadUrl, long apkSize, boolean showAskDialog) {
        UpdateDetailsActivity.start(activity.getApplicationContext(), releaseTitle, releaseNotes,
                downloadUrl, apkSize, showAskDialog);
    }

    public static String formatBytes(long bytes) {
        if (bytes < 1024L) return bytes + " B";
        if (bytes < 1024L * 1024L) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    public static final String METHOD_SYSTEM = "system";
    public static final String METHOD_SHIZUKU = "shizuku";
    public static final String METHOD_ROOT = "root";

    private static final int REQ_SHIZUKU_PERMISSION = 1001;

    public static String getInstallMethod(Context context) {
        return prefs(context).getString("install_method", METHOD_SYSTEM);
    }

    public static void setInstallMethod(Context context, String method) {
        prefs(context).edit().putString("install_method", method).apply();
    }

    public static int getInstallMethodLabel(Context context) {
        String method = getInstallMethod(context);
        if (METHOD_SHIZUKU.equals(method)) return R.string.install_method_shizuku;
        if (METHOD_ROOT.equals(method)) return R.string.install_method_root;
        return R.string.install_method_system;
    }

    /**
     * Called right after the user picks Shizuku so the permission prompt shows
     * immediately, instead of silently deferring to install time. No listener is
     * registered here — we only want the system dialog; the install path re-checks
     * grant state later.
     */
    public static void ensureShizukuPermission() {
        if (!Shizuku.pingBinder()) return;
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            Shizuku.requestPermission(REQ_SHIZUKU_PERMISSION);
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("update_prefs", Context.MODE_PRIVATE);
    }

    private void installApk(File apkFile, boolean interactive) {
        String method = getInstallMethod(activity);
        if (METHOD_SYSTEM.equals(method)) {
            systemInstallApk(apkFile);
        } else if (interactive) {
            activity.runOnUiThread(() -> UpdateInstallActivity.start(activity, apkFile, method));
        } else {
            installInBackground(apkFile, method);
        }
    }

    private void installInBackground(File apkFile, String method) {
        UpdateApkInstaller.Callback callback = new UpdateApkInstaller.Callback() {
            @Override
            public void onSuccess() {
                activity.runOnUiThread(() ->
                        Toast.makeText(activity, R.string.update_installed_restart, Toast.LENGTH_LONG).show());
            }

            @Override
            public void onFailure(int messageRes) {
                activity.runOnUiThread(() ->
                        Toast.makeText(activity, activity.getString(R.string.install_failed, activity.getString(messageRes)), Toast.LENGTH_LONG).show());
            }
        };
        if (METHOD_ROOT.equals(method)) {
            UpdateApkInstaller.installWithRoot(apkFile, callback);
        } else {
            UpdateApkInstaller.installWithShizuku(activity, apkFile, callback);
        }
    }

    private void systemInstallApk(File apkFile) {
        PermissionsHandler handler = PermissionsHandler.getInstance();
        handler.setActivity(activity, permissionResultLauncher);
        handler.requestPermission(PermissionsHandler.PermissionType.UNKNOWN_SOURCES,
                new PermissionsHandler.PermissionResultCallback() {
                    @Override
                    public void onPermissionGranted(PermissionsHandler.PermissionType type) {
                        activity.runOnUiThread(() -> {
                            try {
                                Intent intent = new Intent(Intent.ACTION_VIEW);
                                Uri apkUri;
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                                    apkUri = FileProvider.getUriForFile(
                                            activity,
                                            activity.getPackageName() + ".fileprovider",
                                            apkFile
                                    );
                                    intent.setFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                                } else {
                                    apkUri = Uri.fromFile(apkFile);
                                    intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                }
                                intent.setDataAndType(apkUri, "application/vnd.android.package-archive");
                                activity.startActivity(intent);
                            } catch (Exception e) {
                                Toast.makeText(activity, activity.getString(R.string.install_failed, e.getMessage()), Toast.LENGTH_LONG).show();
                            }
                        });
                    }

                    @Override
                    public void onPermissionDenied(PermissionsHandler.PermissionType type, boolean permanentlyDenied) {
                        activity.runOnUiThread(() ->
                                Toast.makeText(activity, activity.getString(R.string.unknown_sources_permission_message), Toast.LENGTH_LONG).show()
                        );
                    }
                }
        );
    }
}
