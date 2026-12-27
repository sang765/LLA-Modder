package org.levimc.launcher.core.backup;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;

import org.levimc.launcher.core.auth.MsftAccountStore;
import org.levimc.launcher.core.auth.storage.XalExporter;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class LauncherBackupRestorer {
    private static final Gson GSON = new Gson();
    private static final Type ACCOUNT_LIST = new TypeToken<List<MsftAccountStore.MsftAccount>>() {
    }.getType();

    private LauncherBackupRestorer() {
    }

    public static void restore(Context context, JsonObject payload)
            throws IOException, LauncherBackupException {
        LauncherBackupReader.validate(payload);
        Context app = context.getApplicationContext();
        List<Setting> settings = readSettings(payload);
        Set<String> referencedFiles = new HashSet<>();
        for (Setting setting : settings) {
            if ("file".equals(setting.type)) referencedFiles.add(setting.value.getAsString());
        }
        Map<String, byte[]> files = readFiles(payload, referencedFiles);
        List<MsftAccountStore.MsftAccount> accounts = readAccounts(payload);
        Map<String, Map<String, ?>> snapshots = snapshotPreferences(app);
        List<MsftAccountStore.MsftAccount> previousAccounts = new ArrayList<>(MsftAccountStore.list(app));
        Map<String, String> restoredPaths = new HashMap<>();
        List<File> createdFiles = new ArrayList<>();
        try {
            for (Map.Entry<String, byte[]> entry : files.entrySet()) {
                String name = fileNameFor(payload, entry.getKey());
                File directory = new File(app.getFilesDir(), "personalization");
                if (!directory.exists() && !directory.mkdirs()) throw new IOException("Cannot create wallpaper storage");
                File target = new File(directory, "background_" + UUID.randomUUID() + extensionOf(name));
                try (FileOutputStream output = new FileOutputStream(target)) {
                    output.write(entry.getValue());
                }
                createdFiles.add(target);
                restoredPaths.put(entry.getKey(), target.getAbsolutePath());
            }
            applyPreferences(app, settings, restoredPaths);
            XalExporter.clearXalCache(app);
            MsftAccountStore.replaceAll(app, accounts);
            MsftAccountStore.MsftAccount active = MsftAccountStore.getActive(app);
            if (active != null) XalExporter.prepareCachedAccount(app, active);
        } catch (Exception error) {
            for (File file : createdFiles) file.delete();
            try {
                restorePreferences(app, snapshots);
                XalExporter.clearXalCache(app);
                MsftAccountStore.replaceAll(app, previousAccounts);
                MsftAccountStore.MsftAccount active = MsftAccountStore.getActive(app);
                if (active != null) XalExporter.prepareCachedAccount(app, active);
            } catch (Exception ignored) {
            }
            if (error instanceof LauncherBackupException) throw (LauncherBackupException) error;
            if (error instanceof IOException) throw (IOException) error;
            throw new IOException("Could not apply backup", error);
        }
    }

    private static List<Setting> readSettings(JsonObject payload) throws LauncherBackupException {
        List<Setting> result = new ArrayList<>();
        for (JsonElement element : payload.getAsJsonArray("settings")) {
            JsonObject setting = element.getAsJsonObject();
            String store = setting.get("store").getAsString();
            String key = setting.get("key").getAsString();
            if (!LauncherBackupPolicy.allowedKey(store, key)) continue;
            result.add(new Setting(store, key, setting.get("type").getAsString(), setting.get("value")));
        }
        return result;
    }

    private static Map<String, byte[]> readFiles(JsonObject payload, Set<String> referenced)
            throws LauncherBackupException {
        Map<String, byte[]> result = new HashMap<>();
        for (JsonElement element : payload.getAsJsonArray("files")) {
            JsonObject file = element.getAsJsonObject();
            String id = file.get("id").getAsString();
            if (!referenced.contains(id)) continue;
            byte[] bytes;
            try {
                bytes = Base64.getDecoder().decode(file.get("data").getAsString());
            } catch (IllegalArgumentException error) {
                throw new LauncherBackupException(LauncherBackupException.Reason.INVALID_FORMAT,
                        "Invalid wallpaper data");
            }
            result.put(id, bytes);
        }
        for (String id : referenced) {
            if (!result.containsKey(id)) throw new LauncherBackupException(
                    LauncherBackupException.Reason.INVALID_FORMAT, "Missing wallpaper data");
        }
        return result;
    }

    private static String fileNameFor(JsonObject payload, String id) {
        for (JsonElement element : payload.getAsJsonArray("files")) {
            JsonObject file = element.getAsJsonObject();
            if (id.equals(file.get("id").getAsString())) return file.get("name").getAsString();
        }
        return id;
    }

    private static String extensionOf(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) return ".media";
        String extension = name.substring(dot);
        if (extension.length() > 12 || !extension.matches("\\.[A-Za-z0-9]+")) return ".media";
        return extension;
    }

    private static List<MsftAccountStore.MsftAccount> readAccounts(JsonObject payload)
            throws LauncherBackupException {
        JsonObject xbox = payload.getAsJsonObject("xbox");
        List<MsftAccountStore.MsftAccount> accounts;
        try {
            accounts = GSON.fromJson(xbox.getAsJsonArray("accounts"), ACCOUNT_LIST);
        } catch (RuntimeException error) {
            throw new LauncherBackupException(LauncherBackupException.Reason.INVALID_FORMAT,
                    "Invalid Xbox accounts", error);
        }
        if (accounts == null) accounts = new ArrayList<>();
        String activeId = null;
        if (xbox.has("activeId") && !xbox.get("activeId").isJsonNull()) {
            activeId = xbox.get("activeId").getAsString();
        }
        if ((activeId == null || activeId.isEmpty()) && !accounts.isEmpty()) {
            for (MsftAccountStore.MsftAccount account : accounts) {
                if (account.active) {
                    activeId = account.id;
                    break;
                }
            }
        }
        if ((activeId == null || activeId.isEmpty()) && !accounts.isEmpty()) activeId = accounts.get(0).id;
        for (MsftAccountStore.MsftAccount account : accounts) {
            account.active = account.id != null && account.id.equals(activeId);
        }
        return accounts;
    }

    private static Map<String, Map<String, ?>> snapshotPreferences(Context context) {
        Map<String, Map<String, ?>> result = new HashMap<>();
        for (String store : LauncherBackupPolicy.allowedStores()) {
            Map<String, ?> values = context.getSharedPreferences(store, Context.MODE_PRIVATE).getAll();
            Map<String, Object> copy = new HashMap<>();
            for (Map.Entry<String, ?> entry : values.entrySet()) {
                Object value = entry.getValue();
                if (value instanceof Set<?>) copy.put(entry.getKey(), new HashSet<>((Set<?>) value));
                else copy.put(entry.getKey(), value);
            }
            result.put(store, copy);
        }
        return result;
    }

    private static void applyPreferences(Context context, List<Setting> settings,
                                         Map<String, String> restoredPaths)
            throws LauncherBackupException {
        Map<String, SharedPreferences.Editor> editors = new HashMap<>();
        try {
            for (String store : LauncherBackupPolicy.allowedStores()) {
                SharedPreferences prefs = context.getSharedPreferences(store, Context.MODE_PRIVATE);
                SharedPreferences.Editor editor = prefs.edit();
                for (String key : prefs.getAll().keySet()) {
                    if (LauncherBackupPolicy.allowedKey(store, key)) editor.remove(key);
                }
                editors.put(store, editor);
            }
            for (Setting setting : settings) {
                SharedPreferences.Editor editor = editors.get(setting.store);
                if (editor == null) continue;
                putValue(editor, setting, restoredPaths);
            }
            for (SharedPreferences.Editor editor : editors.values()) {
                if (!editor.commit()) throw new LauncherBackupException(
                        LauncherBackupException.Reason.CORRUPTED, "Could not save settings");
            }
        } catch (LauncherBackupException error) {
            throw error;
        } catch (RuntimeException error) {
            throw new LauncherBackupException(LauncherBackupException.Reason.CORRUPTED,
                    "Could not save settings", error);
        }
    }

    private static void putValue(SharedPreferences.Editor editor, Setting setting,
                                 Map<String, String> restoredPaths) throws LauncherBackupException {
        JsonElement value = setting.value;
        switch (setting.type) {
            case "boolean":
                editor.putBoolean(setting.key, value.getAsBoolean());
                break;
            case "int":
                editor.putInt(setting.key, value.getAsInt());
                break;
            case "long":
                editor.putLong(setting.key, value.getAsLong());
                break;
            case "float":
                editor.putFloat(setting.key, value.getAsFloat());
                break;
            case "string":
                editor.putString(setting.key, value.getAsString());
                break;
            case "string_set":
                Set<String> values = new HashSet<>();
                for (JsonElement entry : value.getAsJsonArray()) values.add(entry.getAsString());
                editor.putStringSet(setting.key, values);
                break;
            case "file":
                String path = restoredPaths.get(value.getAsString());
                if (path == null) throw new LauncherBackupException(
                        LauncherBackupException.Reason.INVALID_FORMAT, "Missing wallpaper file");
                editor.putString(setting.key, path);
                break;
            default:
                throw new LauncherBackupException(
                        LauncherBackupException.Reason.INVALID_FORMAT, "Unknown setting type");
        }
    }

    private static void restorePreferences(Context context, Map<String, Map<String, ?>> snapshots) {
        for (String store : LauncherBackupPolicy.allowedStores()) {
            SharedPreferences prefs = context.getSharedPreferences(store, Context.MODE_PRIVATE);
            SharedPreferences.Editor editor = prefs.edit().clear();
            Map<String, ?> values = snapshots.get(store);
            if (values != null) for (Map.Entry<String, ?> entry : values.entrySet()) {
                Object value = entry.getValue();
                if (value instanceof Boolean) editor.putBoolean(entry.getKey(), (Boolean) value);
                else if (value instanceof Integer) editor.putInt(entry.getKey(), (Integer) value);
                else if (value instanceof Long) editor.putLong(entry.getKey(), (Long) value);
                else if (value instanceof Float) editor.putFloat(entry.getKey(), (Float) value);
                else if (value instanceof String) editor.putString(entry.getKey(), (String) value);
                else if (value instanceof Set<?>) {
                    Set<String> strings = new HashSet<>();
                    for (Object item : (Set<?>) value) if (item instanceof String) strings.add((String) item);
                    editor.putStringSet(entry.getKey(), strings);
                }
            }
            editor.commit();
        }
    }

    private static final class Setting {
        final String store;
        final String key;
        final String type;
        final JsonElement value;

        Setting(String store, String key, String type, JsonElement value) {
            this.store = store;
            this.key = key;
            this.type = type;
            this.value = value;
        }
    }
}
