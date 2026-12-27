package org.levimc.launcher.core.backup;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class LauncherBackupReader {
    private static final String[] TYPES = {"boolean", "int", "long", "float", "string",
            "string_set", "file"};

    private LauncherBackupReader() {
    }

    public static JsonObject read(InputStream input, String password)
            throws IOException, LauncherBackupException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[65536];
        int total = 0;
        int read;
        while ((read = input.read(buffer)) != -1) {
            total += read;
            if (total > LauncherBackupFormat.MAX_BACKUP_FILE_BYTES) {
                throw new LauncherBackupException(LauncherBackupException.Reason.TOO_LARGE,
                        "Backup is too large");
            }
            output.write(buffer, 0, read);
        }
        JsonObject payload = LauncherBackupCodec.decrypt(output.toByteArray(), password);
        validate(payload);
        return payload;
    }

    public static void validate(JsonObject payload) throws LauncherBackupException {
        if (payload == null) throw invalid("Missing backup");
        JsonElement format = payload.get("format");
        if (format == null || !format.isJsonPrimitive() || !format.getAsJsonPrimitive().isNumber()
                || format.getAsInt() != LauncherBackupFormat.FORMAT_VERSION) {
            throw new LauncherBackupException(LauncherBackupException.Reason.UNSUPPORTED_VERSION,
                    "Unsupported backup content");
        }
        JsonObject source = object(payload, "source");
        String sourcePackage = string(source, "package");
        if (!LauncherBackupFormat.REBRAND_SOURCE_PACKAGE.equals(sourcePackage)) {
            throw invalid("Backup came from an unsupported app");
        }
        string(source, "versionName");
        string(payload, "createdAt");
        JsonArray settings = array(payload, "settings");
        JsonArray files = array(payload, "files");
        Set<String> fileIds = validateFiles(files);
        for (JsonElement element : settings) {
            if (!element.isJsonObject()) throw invalid("Invalid setting entry");
            validateSetting(element.getAsJsonObject(), fileIds);
        }
        validateAccounts(object(payload, "xbox"));
    }

    private static Set<String> validateFiles(JsonArray files) throws LauncherBackupException {
        Set<String> ids = new HashSet<>();
        long total = 0L;
        if (files.size() > 16) throw invalid("Too many backup files");
        for (JsonElement element : files) {
            if (!element.isJsonObject()) throw invalid("Invalid backup file");
            JsonObject file = element.getAsJsonObject();
            String id = string(file, "id");
            String name = string(file, "name");
            String data = string(file, "data");
            String digest = string(file, "sha256");
            if (id.isEmpty() || id.length() > 80 || !ids.add(id)) throw invalid("Invalid file id");
            if (name.isEmpty() || name.length() > 160 || name.indexOf('/') >= 0
                    || name.indexOf('\\') >= 0 || name.contains("..")) {
                throw invalid("Invalid file name");
            }
            byte[] bytes;
            try {
                bytes = Base64.getDecoder().decode(data);
            } catch (IllegalArgumentException error) {
                throw invalid("Invalid file data");
            }
            if (bytes.length == 0 || bytes.length > LauncherBackupFormat.MAX_FILE_BYTES) {
                throw invalid("Invalid file size");
            }
            total += bytes.length;
            if (total > LauncherBackupFormat.MAX_TOTAL_FILE_BYTES) throw invalid("Backup files are too large");
            if (!Integer.toString(bytes.length).equals(number(file, "size"))) {
                throw invalid("File size mismatch");
            }
            if (!sha256(bytes).equals(digest)) throw invalid("File checksum mismatch");
        }
        return ids;
    }

    private static void validateSetting(JsonObject setting, Set<String> fileIds)
            throws LauncherBackupException {
        String store = string(setting, "store");
        String key = string(setting, "key");
        String type = string(setting, "type");
        if (store.isEmpty() || key.isEmpty() || !contains(TYPES, type)) throw invalid("Invalid setting type");
        if (type.length() > 32 || store.length() > 80 || key.length() > 160) throw invalid("Invalid setting key");
        if (!LauncherBackupPolicy.allowedKey(store, key)) return;
        JsonElement value = setting.get("value");
        if (value == null) throw invalid("Missing setting value");
        boolean fileKey = LauncherBackupPolicy.isFileKey(store, key);
        if (fileKey != "file".equals(type)) throw invalid("Invalid wallpaper setting");
        if ("file".equals(type)) {
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                throw invalid("Invalid file reference");
            }
            if (!fileIds.contains(value.getAsString())) throw invalid("Missing backup file");
            return;
        }
        switch (type) {
            case "boolean":
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
                    throw invalid("Invalid boolean setting");
                }
                break;
            case "int":
            case "long":
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
                    throw invalid("Invalid number setting");
                }
                try {
                    if ("int".equals(type)) value.getAsInt();
                    else value.getAsLong();
                } catch (RuntimeException error) {
                    throw invalid("Invalid number setting");
                }
                break;
            case "float":
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
                    throw invalid("Invalid number setting");
                }
                try {
                    value.getAsFloat();
                } catch (RuntimeException error) {
                    throw invalid("Invalid number setting");
                }
                break;
            case "string":
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()
                        || value.getAsString().length() > 200_000) {
                    throw invalid("Invalid string setting");
                }
                break;
            case "string_set":
                if (!value.isJsonArray()) throw invalid("Invalid string set");
                for (JsonElement entry : value.getAsJsonArray()) {
                    if (!entry.isJsonPrimitive() || !entry.getAsJsonPrimitive().isString()) {
                        throw invalid("Invalid string set");
                    }
                }
                break;
            default:
                throw invalid("Unknown setting type");
        }
    }

    private static void validateAccounts(JsonObject xbox) throws LauncherBackupException {
        JsonArray accounts = array(xbox, "accounts");
        if (accounts.size() > 100) throw invalid("Too many accounts");
        Set<String> ids = new HashSet<>();
        for (JsonElement element : accounts) {
            if (!element.isJsonObject()) throw invalid("Invalid Xbox account");
            JsonObject account = element.getAsJsonObject();
            String id = string(account, "id");
            String userId = string(account, "msUserId");
            if (id.isEmpty() || id.length() > 120 || !ids.add(id) || userId.length() > 300) {
                throw invalid("Invalid Xbox account");
            }
            if (account.has("serializedAuthManager") && !account.get("serializedAuthManager").isJsonNull()) {
                String auth = string(account, "serializedAuthManager");
                if (auth.length() > 1_000_000) throw invalid("Xbox account is too large");
            }
        }
        if (xbox.has("activeId") && !xbox.get("activeId").isJsonNull()) {
            String activeId = string(xbox, "activeId");
            if (!activeId.isEmpty() && !ids.contains(activeId)) throw invalid("Missing active Xbox account");
        }
    }

    public static String sourceVersion(JsonObject payload) {
        JsonObject source = payload.getAsJsonObject("source");
        JsonElement value = source == null ? null : source.get("versionName");
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }

    public static String createdAt(JsonObject payload) {
        JsonElement value = payload.get("createdAt");
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }

    public static int accountCount(JsonObject payload) {
        return payload.getAsJsonObject("xbox").getAsJsonArray("accounts").size();
    }

    public static int settingCount(JsonObject payload) {
        int count = 0;
        for (JsonElement element : payload.getAsJsonArray("settings")) {
            JsonObject setting = element.getAsJsonObject();
            JsonElement store = setting.get("store");
            JsonElement key = setting.get("key");
            if (store != null && key != null && store.isJsonPrimitive() && key.isJsonPrimitive()
                    && LauncherBackupPolicy.allowedKey(store.getAsString(), key.getAsString())) count++;
        }
        return count;
    }

    private static String sha256(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte value : digest) result.append(String.format("%02x", value));
            return result.toString();
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private static boolean contains(String[] values, String value) {
        for (String candidate : values) if (candidate.equals(value)) return true;
        return false;
    }

    private static JsonObject object(JsonObject parent, String key) throws LauncherBackupException {
        JsonElement element = parent.get(key);
        if (element == null || !element.isJsonObject()) throw invalid("Missing " + key);
        return element.getAsJsonObject();
    }

    private static JsonArray array(JsonObject parent, String key) throws LauncherBackupException {
        JsonElement element = parent.get(key);
        if (element == null || !element.isJsonArray()) throw invalid("Missing " + key);
        return element.getAsJsonArray();
    }

    private static String string(JsonObject parent, String key) throws LauncherBackupException {
        JsonElement element = parent.get(key);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()
                || !element.getAsJsonPrimitive().isString()) {
            throw invalid("Invalid " + key);
        }
        return element.getAsString();
    }

    private static String number(JsonObject parent, String key) throws LauncherBackupException {
        JsonElement element = parent.get(key);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw invalid("Invalid " + key);
        }
        return element.getAsString();
    }

    private static LauncherBackupException invalid(String message) {
        return new LauncherBackupException(LauncherBackupException.Reason.INVALID_FORMAT, message);
    }
}
