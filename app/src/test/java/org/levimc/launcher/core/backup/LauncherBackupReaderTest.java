package org.levimc.launcher.core.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import org.junit.Test;

import java.io.ByteArrayInputStream;

public class LauncherBackupReaderTest {
    private static JsonObject payload(String sourcePackage) {
        JsonObject payload = new JsonObject();
        payload.addProperty("format", LauncherBackupFormat.FORMAT_VERSION);
        payload.addProperty("createdAt", "2026-12-28T00:00:00Z");
        JsonObject source = new JsonObject();
        source.addProperty("package", sourcePackage);
        source.addProperty("brand", "LeviLauncher Modder");
        source.addProperty("versionName", "v1.7.8-modder.15");
        payload.add("source", source);
        payload.add("settings", new JsonArray());
        JsonObject xbox = new JsonObject();
        xbox.add("accounts", new JsonArray());
        payload.add("xbox", xbox);
        payload.add("files", new JsonArray());
        return payload;
    }

    @Test
    public void acceptsValidEncryptedBackupFromOldPackage() throws Exception {
        byte[] sealed = LauncherBackupCodec.encrypt(payload("org.levimc.launcher"), "correct horse battery");
        JsonObject restored = LauncherBackupReader.read(
                new ByteArrayInputStream(sealed), "correct horse battery");
        assertEquals("v1.7.8-modder.15", LauncherBackupReader.sourceVersion(restored));
        assertEquals(0, LauncherBackupReader.accountCount(restored));
    }

    @Test
    public void rejectsBackupFromDifferentPackage() {
        LauncherBackupException error = assertThrows(LauncherBackupException.class,
                () -> LauncherBackupReader.validate(payload("io.github.sang765.llam")));
        assertEquals(LauncherBackupException.Reason.INVALID_FORMAT, error.reason());
    }

    @Test
    public void rejectsMalformedSetting() {
        JsonObject payload = payload("org.levimc.launcher");
        JsonArray settings = new JsonArray();
        JsonObject setting = new JsonObject();
        setting.addProperty("store", "theme_prefs");
        setting.addProperty("key", "theme_mode");
        setting.addProperty("type", "int");
        setting.addProperty("value", "dark");
        settings.add(setting);
        payload.add("settings", settings);
        assertThrows(LauncherBackupException.class, () -> LauncherBackupReader.validate(payload));
    }
}
