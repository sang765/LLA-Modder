package org.levimc.launcher.core.backup;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import org.levimc.launcher.R;
import org.levimc.launcher.core.auth.MsftAccountStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class LauncherBackupExporter {
    private static final Gson GSON = new Gson();
    private static final String[] PATH_KEYS = {"bg_image_path", "bg_poster_path"};

    private LauncherBackupExporter() {
    }

    public static void export(Context context, OutputStream output, String password)
            throws IOException, LauncherBackupException {
        JsonObject payload = buildPayload(context);
        byte[] encrypted = LauncherBackupCodec.encrypt(payload, password);
        output.write(encrypted);
        output.flush();
    }

    public static JsonObject buildPayload(Context context) throws LauncherBackupException {
        Context app = context.getApplicationContext();
        JsonObject payload = new JsonObject();
        payload.addProperty("format", LauncherBackupFormat.FORMAT_VERSION);
        payload.addProperty("createdAt", Instant.now().toString());

        JsonObject source = new JsonObject();
        source.addProperty("package", app.getPackageName());
        source.addProperty("brand", app.getString(R.string.app_name));
        String version = "";
        try {
            version = app.getPackageManager().getPackageInfo(app.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        source.addProperty("versionName", version == null ? "" : version);
        payload.add("source", source);

        JsonArray files = new JsonArray();
        JsonArray settings = new JsonArray();
        Map<String, String> writtenFiles = new HashMap<>();
        long[] totalFileBytes = {0L};
        for (String store : allowedStores()) {
            SharedPreferences prefs = app.getSharedPreferences(store, Context.MODE_PRIVATE);
            Map<String, ?> values = prefs.getAll();
            List<String> keys = new ArrayList<>(values.keySet());
            keys.sort(String::compareTo);
            for (String key : keys) {
                if (!allowedKey(store, key)) continue;
                if (isFileKey(store, key)) {
                    Object raw = values.get(key);
                    if (!(raw instanceof String)) continue;
                    String fileId = addFile(app, files, writtenFiles, totalFileBytes, (String) raw);
                    if (fileId != null) addSetting(settings, store, key, "file", fileId);
                    continue;
                }
                addPreference(settings, store, key, values.get(key));
            }
        }
        payload.add("settings", settings);
        payload.add("files", files);

        JsonObject xbox = new JsonObject();
        MsftAccountStore.MsftAccount active = MsftAccountStore.getActive(app);
        if (active != null) xbox.addProperty("activeId", active.id);
        JsonArray accounts = new JsonArray();
        for (MsftAccountStore.MsftAccount account : MsftAccountStore.list(app)) {
            accounts.add(GSON.toJsonTree(account));
        }
        xbox.add("accounts", accounts);
        payload.add("xbox", xbox);
        return payload;
    }

    private static String[] allowedStores() {
        return new String[]{"feature_settings", "theme_prefs", "personalization_prefs",
                "ui_prefs", "settings", "mod_menu_wind_appearance"};
    }

    private static boolean allowedKey(String store, String key) {
        if ("feature_settings".equals(store)) return "settings_json".equals(key);
        if ("theme_prefs".equals(store)) return "theme_mode".equals(key)
                || "schedule_start".equals(key) || "schedule_end".equals(key);
        if ("settings".equals(store)) return "language".equals(key);
        if ("mod_menu_wind_appearance".equals(store)) return true;
        if ("ui_prefs".equals(store)) return key.startsWith("base_mode_")
                || key.startsWith("base_color_") || key.startsWith("base_opacity_");
        if ("personalization_prefs".equals(store)) {
            if (isFileKey(store, key)) return true;
            if (key.startsWith("bgopt_")) return true;
            return switch (key) {
                case "accent_color", "wallpaper_accent_color", "wallpaper_accent_enabled",
                        "accent_color_light", "accent_color_dark", "bg_image_blur",
                        "bg_image_brightness", "nav_bar_position", "tab_swipe_nav",
                        "bg_animation", "bg_opacity", "seasonal_snowfall", "bg_media_type" -> true;
                default -> false;
            };
        }
        return false;
    }

    private static boolean isFileKey(String store, String key) {
        if (!"personalization_prefs".equals(store)) return false;
        for (String candidate : PATH_KEYS) if (candidate.equals(key)) return true;
        return false;
    }

    private static String addFile(Context app, JsonArray files, Map<String, String> writtenFiles,
                                   long[] totalFileBytes, String path) throws LauncherBackupException {
        if (path == null || path.isEmpty()) return null;
        File file = new File(path);
        try {
            File root = new File(app.getFilesDir(), "personalization").getCanonicalFile();
            File canonical = file.getCanonicalFile();
            if (!root.equals(canonical.getParentFile()) || !canonical.isFile()) return null;
            String existing = writtenFiles.get(canonical.getAbsolutePath());
            if (existing != null) return existing;
            if (canonical.length() <= 0) return null;
            if (canonical.length() > LauncherBackupFormat.MAX_FILE_BYTES
                    || totalFileBytes[0] + canonical.length() > LauncherBackupFormat.MAX_TOTAL_FILE_BYTES) {
                throw new LauncherBackupException(LauncherBackupException.Reason.TOO_LARGE,
                        "Wallpaper file is too large for backup");
            }
            byte[] bytes = readFile(canonical);
            String id = "file-" + (writtenFiles.size() + 1);
            writtenFiles.put(canonical.getAbsolutePath(), id);
            totalFileBytes[0] += bytes.length;
            JsonObject entry = new JsonObject();
            entry.addProperty("id", id);
            entry.addProperty("name", canonical.getName());
            entry.addProperty("size", bytes.length);
            entry.addProperty("sha256", sha256(bytes));
            entry.addProperty("data", Base64.getEncoder().encodeToString(bytes));
            files.add(entry);
            return id;
        } catch (LauncherBackupException error) {
            throw error;
        } catch (IOException | RuntimeException error) {
            throw new LauncherBackupException(LauncherBackupException.Reason.CORRUPTED,
                    "Could not read wallpaper file", error);
        }
    }

    private static byte[] readFile(File file) throws IOException {
        try (FileInputStream input = new FileInputStream(file)) {
            byte[] bytes = new byte[(int) file.length()];
            int offset = 0;
            while (offset < bytes.length) {
                int read = input.read(bytes, offset, bytes.length - offset);
                if (read < 0) break;
                offset += read;
            }
            if (offset != bytes.length) {
                byte[] result = new byte[offset];
                System.arraycopy(bytes, 0, result, 0, offset);
                return result;
            }
            return bytes;
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte value : digest) result.append(String.format("%02x", value));
            return result.toString();
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private static void addPreference(JsonArray settings, String store, String key, Object value) {
        if (value instanceof Boolean) {
            addSetting(settings, store, key, "boolean", value);
        } else if (value instanceof Integer) {
            addSetting(settings, store, key, "int", value);
        } else if (value instanceof Long) {
            addSetting(settings, store, key, "long", value);
        } else if (value instanceof Float) {
            addSetting(settings, store, key, "float", value);
        } else if (value instanceof String) {
            addSetting(settings, store, key, "string", value);
        } else if (value instanceof Set<?>) {
            JsonArray strings = new JsonArray();
            List<String> sorted = new ArrayList<>();
            for (Object entry : (Set<?>) value) if (entry instanceof String) sorted.add((String) entry);
            sorted.sort(String::compareTo);
            for (String entry : sorted) strings.add(entry);
            addSetting(settings, store, key, "string_set", strings);
        }
    }

    private static void addSetting(JsonArray settings, String store, String key, String type, Object value) {
        JsonObject setting = new JsonObject();
        setting.addProperty("store", store);
        setting.addProperty("key", key);
        setting.addProperty("type", type);
        JsonElement element;
        if (value instanceof JsonElement) element = (JsonElement) value;
        else if (value instanceof String) element = GSON.toJsonTree(value);
        else if (value instanceof Boolean) element = GSON.toJsonTree(value);
        else if (value instanceof Number) element = GSON.toJsonTree(value);
        else element = GSON.toJsonTree(value);
        setting.add("value", element);
        settings.add(setting);
    }
}
