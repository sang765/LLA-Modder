package org.levimc.launcher.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Test;

public class GithubReleaseUpdaterMigrationTest {
    private static JsonArray releases(String json) {
        return JsonParser.parseString(json).getAsJsonArray();
    }

    @Test
    public void oldBrandReleasesAreIgnored() {
        JsonArray list = releases("[{\"tag_name\":\"v1.7.8-modder.15\",\"name\":\"Final old\","
                + "\"assets\":[{\"name\":\"LeviLauncher-Modder-v1.7.8-modder.15-arm64-v8a-release.apk\","
                + "\"browser_download_url\":\"https://example.com/old.apk\",\"size\":10}]}]");
        assertNull(GithubReleaseUpdater.selectLlamMigration(list, new String[]{"arm64-v8a"}));
    }

    @Test
    public void stableLlamReleaseIsFoundWithoutComparingVersions() {
        JsonArray list = releases("[{\"tag_name\":\"v1.0.0\",\"name\":\"LLAM 1.0\","
                + "\"assets\":[{\"name\":\"LLAM-v1.0.0-arm64-v8a-release.apk\","
                + "\"browser_download_url\":\"https://example.com/llam.apk\",\"size\":20}]}]");
        GithubReleaseUpdater.Release release = GithubReleaseUpdater.selectLlamMigration(
                list, new String[]{"arm64-v8a"});
        assertEquals("v1.0.0", release.version);
        assertEquals("https://example.com/llam.apk", release.apkUrl);
    }

    @Test
    public void prereleaseIsNotUsedForMigration() {
        JsonArray list = releases("[{\"tag_name\":\"v1.0.0-beta.1\",\"prerelease\":true,"
                + "\"assets\":[{\"name\":\"LLAM-v1.0.0-beta.1-universal-release.apk\","
                + "\"browser_download_url\":\"https://example.com/beta.apk\",\"size\":20}]}]");
        assertNull(GithubReleaseUpdater.selectLlamMigration(list, new String[]{"arm64-v8a"}));
    }

    @Test
    public void matchingAbiIsPreferredOverUniversal() {
        JsonArray list = releases("[{\"tag_name\":\"v1.0.0\","
                + "\"assets\":["
                + "{\"name\":\"LLAM-v1.0.0-universal-release.apk\","
                + "\"browser_download_url\":\"https://example.com/universal.apk\",\"size\":20},"
                + "{\"name\":\"LLAM-v1.0.0-armeabi-v7a-release.apk\","
                + "\"browser_download_url\":\"https://example.com/arm32.apk\",\"size\":20},"
                + "{\"name\":\"LLAM-v1.0.0-arm64-v8a-release.apk\","
                + "\"browser_download_url\":\"https://example.com/arm64.apk\",\"size\":20}]}]");
        GithubReleaseUpdater.Release release = GithubReleaseUpdater.selectLlamMigration(
                list, new String[]{"arm64-v8a"});
        assertEquals("https://example.com/arm64.apk", release.apkUrl);
    }
}
