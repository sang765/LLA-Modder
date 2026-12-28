package org.levimc.launcher.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;

import org.junit.Test;

public class GithubReleaseUpdaterLlamTest {
    private static JsonArray releases(String json) {
        return JsonParser.parseString(json).getAsJsonArray();
    }

    @Test
    public void oldBrandAssetsAreNeverOfferedAsLlamUpdates() {
        JsonArray list = releases("[{\"tag_name\":\"v9.0.0\",\"assets\":["
                + "{\"name\":\"LeviLauncher-Modder-v9.0.0-universal-release.apk\","
                + "\"browser_download_url\":\"https://example.com/old.apk\",\"size\":10}]}]");
        assertNull(GithubReleaseUpdater.select(list, "v1.0.0", true));
    }

    @Test
    public void llamaAssetIsSelectedForLlamUpdate() {
        JsonArray list = releases("[{\"tag_name\":\"v1.1.0\",\"assets\":["
                + "{\"name\":\"LLAM-v1.1.0-arm64-v8a-release.apk\","
                + "\"browser_download_url\":\"https://example.com/llam.apk\",\"size\":20}]}]");
        GithubReleaseUpdater.Release release = GithubReleaseUpdater.select(list, "v1.0.0", false);
        assertEquals("v1.1.0", release.version);
        assertEquals("https://example.com/llam.apk", release.apkUrl);
    }
}
