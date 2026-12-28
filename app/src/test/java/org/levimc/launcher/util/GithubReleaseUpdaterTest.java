package org.levimc.launcher.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;

import org.junit.Test;

import java.util.List;

public class GithubReleaseUpdaterTest {
    private static JsonArray releases() {
        return JsonParser.parseString("["
                + "{\"tag_name\":\"v1.3.0-beta.1\",\"prerelease\":true,\"assets\":[{\"name\":\"LLAM-v1.3.0-beta.1-universal-release.apk\",\"browser_download_url\":\"https://github.com/x/b.apk\"}]},"
                + "{\"tag_name\":\"v1.2.1\",\"prerelease\":false,\"assets\":[{\"name\":\"notes.txt\",\"browser_download_url\":\"https://github.com/x/n\"}]},"
                + "{\"tag_name\":\"v1.2.0\",\"name\":\"LLAM v1.2.0\",\"body\":\"Release notes body\",\"prerelease\":false,"
                + "\"assets\":[{\"name\":\"LLAM-v1.2.0-arm64-v8a-release.apk\",\"browser_download_url\":\"https://github.com/x/a.apk\",\"size\":12345}]}"
                + "]").getAsJsonArray();
    }

    @Test
    public void selectsTheNewestReleaseWithAnApkAndPrereleasesOnlyForBeta() {
        GithubReleaseUpdater.Release release = GithubReleaseUpdater.select(releases(), "1.1.0", false);
        assertEquals("v1.2.0", release.version);
        assertEquals("LLAM v1.2.0", release.title);
        assertEquals("Release notes body", release.notes);
        assertEquals("https://github.com/x/a.apk", release.apkUrl);
        assertEquals(12345L, release.apkSize);
        assertEquals("v1.3.0-beta.1", GithubReleaseUpdater.select(releases(), "1.1.0", true).version);
        assertNull(GithubReleaseUpdater.select(releases(), "1.2.0", false));
        assertTrue(GithubReleaseUpdater.compareVersion("1.3.0", "1.3.0-beta.1") > 0);
        assertTrue(GithubReleaseUpdater.acceptBeta(false, "1.3.0-beta.1"));
        assertFalse(GithubReleaseUpdater.acceptBeta(false, "1.3.0"));
    }

    @Test
    public void fallsBackThroughTheProxies() {
        List<String> api = GithubReleaseUpdater.releaseApiUrls("https://api.github.com/repos/o/r/releases", false);
        assertEquals("https://api.github.com/repos/o/r/releases", api.get(0));
        assertEquals("https://ghproxy.vip/https://api.github.com/repos/o/r/releases", api.get(1));
        assertEquals("https://gh-proxy.org/https://api.github.com/repos/o/r/releases", api.get(api.size() - 1));
        List<String> mirrored = GithubReleaseUpdater.releaseApiUrls("https://api.github.com/repos/o/r/releases", true);
        assertEquals("https://api.github.com/repos/o/r/releases", mirrored.get(mirrored.size() - 1));
        List<String> dl = GithubReleaseUpdater.downloadUrls("https://github.com/o/r/releases/download/v1/a.apk", true);
        assertEquals("https://gh-proxy.org/https://github.com/o/r/releases/download/v1/a.apk", dl.get(0));
        assertEquals("https://github.com/o/r/releases/download/v1/a.apk", dl.get(dl.size() - 1));
    }

    @Test
    public void fallsBackToTagEmptyNotesAndMinusOneSize() {
        JsonArray releases = JsonParser.parseString("["
                + "{\"tag_name\":\"v2.0.0\",\"prerelease\":false,"
                + "\"assets\":[{\"name\":\"LLAM-v2.0.0-universal-release.apk\",\"browser_download_url\":\"https://github.com/x/a.apk\"}]}"
                + "]").getAsJsonArray();
        GithubReleaseUpdater.Release release = GithubReleaseUpdater.select(releases, "1.0.0", false);
        assertEquals("v2.0.0", release.title);
        assertEquals("", release.notes);
        assertEquals(-1L, release.apkSize);
    }
}
