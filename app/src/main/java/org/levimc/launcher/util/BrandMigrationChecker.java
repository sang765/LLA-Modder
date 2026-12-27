package org.levimc.launcher.util;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.widget.Toast;

import org.levimc.launcher.R;
import org.levimc.launcher.ui.activities.BrandMigrationActivity;

import java.util.concurrent.atomic.AtomicBoolean;

public final class BrandMigrationChecker {
    public static final String LLAM_PACKAGE = "io.github.sang765.llam";
    private static final String OWNER = "sang765";
    private static final String REPO = "LLA-Modder";
    private static final String PREFS = "brand_migration";
    private static final String KEY_AUTO_SUPPRESSED = "auto_suppressed";
    private static final AtomicBoolean CHECKING = new AtomicBoolean();
    private static final AtomicBoolean DIALOG_ACTIVE = new AtomicBoolean();

    private BrandMigrationChecker() {
    }

    public static void checkOnLaunch(Activity activity) {
        if (activity == null || isAutoSuppressed(activity)) return;
        check(activity, false);
    }

    public static void checkManually(Activity activity) {
        if (activity == null) return;
        check(activity, true);
    }

    private static void check(Activity activity, boolean manual) {
        if (!CHECKING.compareAndSet(false, true)) {
            if (manual) Toast.makeText(activity, R.string.update_check_in_progress, Toast.LENGTH_SHORT).show();
            return;
        }
        Context app = activity.getApplicationContext();
        new Thread(() -> {
            GithubReleaseUpdater.Release release = null;
            Exception failure = null;
            try {
                release = new GithubReleaseUpdater(activity, OWNER, REPO, null).fetchLlamMigrationRelease();
            } catch (Exception error) {
                failure = error;
            }
            final GithubReleaseUpdater.Release found = release;
            final Exception error = failure;
            activity.runOnUiThread(() -> {
                CHECKING.set(false);
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (error != null) {
                    if (manual) Toast.makeText(activity,
                            activity.getString(R.string.update_check_failed, error.getMessage()),
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                if (found == null) {
                    if (manual) Toast.makeText(activity, R.string.brand_migration_no_release,
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                if (!manual && isAutoSuppressed(app)) return;
                if (!DIALOG_ACTIVE.compareAndSet(false, true)) return;
                BrandMigrationActivity.start(activity, found.title, found.notes, found.apkUrl,
                        found.apkSize, LLAM_PACKAGE);
            });
        }, "llam-migration-check").start();
    }

    public static void dialogFinished() {
        DIALOG_ACTIVE.set(false);
    }

    public static void suppressAutoPrompt(Context context) {
        context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_AUTO_SUPPRESSED, true).apply();
    }

    public static boolean isAutoSuppressed(Context context) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return prefs.getBoolean(KEY_AUTO_SUPPRESSED, false);
    }
}
