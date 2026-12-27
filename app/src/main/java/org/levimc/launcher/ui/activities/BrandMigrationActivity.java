package org.levimc.launcher.ui.activities;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.ContextCompat;

import org.levimc.launcher.R;
import org.levimc.launcher.core.backup.LauncherBackupExporter;
import org.levimc.launcher.core.backup.LauncherBackupFormat;
import org.levimc.launcher.ui.dialogs.CustomAlertDialog;
import org.levimc.launcher.ui.dialogs.LauncherDialogBuilder;
import org.levimc.launcher.ui.dialogs.LauncherDialogs;
import org.levimc.launcher.ui.widget.UiKit;
import org.levimc.launcher.util.BrandMigrationChecker;

import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class BrandMigrationActivity extends AppCompatActivity {
    private static final String EXTRA_TITLE = "release_title";
    private static final String EXTRA_NOTES = "notes";
    private static final String EXTRA_URL = "url";
    private static final String EXTRA_SIZE = "apk_size";
    private static final String EXTRA_PACKAGE = "expected_package";

    private final ExecutorService exporter = Executors.newSingleThreadExecutor();
    private ActivityResultLauncher<String> exportLauncher;
    private String releaseTitle = "";
    private String releaseNotes = "";
    private String releaseUrl = "";
    private long releaseSize = -1L;
    private String expectedPackage = BrandMigrationChecker.LLAM_PACKAGE;
    private boolean finishingChoice;

    public static void start(Activity activity, String title, String notes, String url, long size,
                             String expectedPackage) {
        Intent intent = new Intent(activity, BrandMigrationActivity.class)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_NOTES, notes)
                .putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_SIZE, size)
                .putExtra(EXTRA_PACKAGE, expectedPackage);
        activity.startActivity(intent);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window window = getWindow();
        window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        window.setDimAmount(0.45f);
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        releaseTitle = getIntent().getStringExtra(EXTRA_TITLE);
        releaseNotes = getIntent().getStringExtra(EXTRA_NOTES);
        releaseUrl = getIntent().getStringExtra(EXTRA_URL);
        releaseSize = getIntent().getLongExtra(EXTRA_SIZE, -1L);
        String pkg = getIntent().getStringExtra(EXTRA_PACKAGE);
        if (pkg != null && !pkg.isEmpty()) expectedPackage = pkg;
        exportLauncher = registerForActivityResult(new ActivityResultContracts.CreateDocument(
                LauncherBackupFormat.MIME_TYPE), uri -> {
            if (uri == null) {
                if (!isFinishing()) showMigrationDialog();
            } else {
                showPasswordDialog(uri);
            }
        });
        showMigrationDialog();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        BrandMigrationChecker.dialogFinished();
        exporter.shutdownNow();
    }

    private void showMigrationDialog() {
        if (isFinishing() || isDestroyed()) return;
        boolean[] handled = {false};
        String message = getString(R.string.brand_migration_message) + "\n\n"
                + getString(R.string.brand_migration_backup_scope);
        CustomAlertDialog dialog = new CustomAlertDialog(this)
                .setTitleText(getString(R.string.brand_migration_title))
                .setMessage(message)
                .setCustomView(buildBrandRow())
                .setBlurBackground(true)
                .setNegativeButton(getString(R.string.brand_migration_export), v -> {
                    handled[0] = true;
                    launchExport();
                })
                .setNeutralButton(getString(R.string.brand_migration_skip), v -> {
                    handled[0] = true;
                    finishingChoice = true;
                    BrandMigrationChecker.suppressAutoPrompt(this);
                    finish();
                })
                .setPositiveButton(getString(R.string.brand_migration_download), v -> {
                    handled[0] = true;
                    finishingChoice = true;
                    BrandMigrationChecker.suppressAutoPrompt(this);
                    UpdateDetailsActivity.start(this, releaseTitle, releaseNotes, releaseUrl,
                            releaseSize, false, expectedPackage, true);
                    finish();
                });
        dialog.setOnDismissListener(d -> {
            if (!handled[0] && !finishingChoice && !isFinishing()) finish();
        });
        dialog.show();
    }

    private View buildBrandRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.setPadding(0, LauncherDialogs.dp(this, 2), 0, LauncherDialogs.dp(this, 2));

        ImageView oldIcon = new ImageView(this);
        oldIcon.setImageDrawable(ContextCompat.getDrawable(this, R.mipmap.ic_launcher));
        oldIcon.setContentDescription(getString(R.string.app_name));
        row.addView(brandColumn(oldIcon, getString(R.string.app_name)));

        TextView arrow = new TextView(this);
        arrow.setText("→");
        arrow.setTextSize(22);
        arrow.setTextColor(LauncherDialogs.secondary(this));
        arrow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams arrowParams = new LinearLayout.LayoutParams(
                LauncherDialogs.dp(this, 40), ViewGroup.LayoutParams.WRAP_CONTENT);
        arrow.setLayoutParams(arrowParams);
        row.addView(arrow);

        TextView mark = new TextView(this);
        mark.setText("LLAM");
        mark.setTextSize(13);
        mark.setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL));
        mark.setTextColor(Color.WHITE);
        mark.setGravity(Gravity.CENTER);
        GradientDrawable background = new GradientDrawable();
        background.setCornerRadius(LauncherDialogs.dp(this, 13));
        background.setColor(UiKit.accent(this));
        mark.setBackground(background);
        mark.setContentDescription("LLAM");
        row.addView(brandColumn(mark, "LLAM"));
        return row;
    }

    private View brandColumn(View icon, String label) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        int size = LauncherDialogs.dp(this, 48);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(size, size);
        icon.setLayoutParams(iconParams);
        column.addView(icon);
        TextView name = new TextView(this);
        name.setText(label);
        name.setTextSize(11);
        name.setTextColor(LauncherDialogs.secondary(this));
        name.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameParams.topMargin = LauncherDialogs.dp(this, 6);
        name.setLayoutParams(nameParams);
        column.addView(name);
        return column;
    }

    private void launchExport() {
        String name = "LLAM-backup-" + new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US)
                .format(new Date()) + LauncherBackupFormat.EXTENSION;
        exportLauncher.launch(name);
    }

    private void showPasswordDialog(Uri uri) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(LauncherDialogs.dp(this, 22), LauncherDialogs.dp(this, 6),
                LauncherDialogs.dp(this, 22), 0);

        EditText first = passwordInput(getString(R.string.backup_password));
        EditText second = passwordInput(getString(R.string.backup_password_confirm));
        content.addView(first);
        LinearLayout.LayoutParams secondParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        secondParams.topMargin = LauncherDialogs.dp(this, 10);
        content.addView(second, secondParams);

        AlertDialog dialog = new LauncherDialogBuilder(this)
                .setTitle(R.string.backup_export_password_title)
                .setMessage(R.string.backup_export_password_message)
                .setView(content)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.brand_migration_export, null)
                .show();
        boolean[] accepted = {false};
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String password = first.getText().toString();
            if (password.length() < 8) {
                first.setError(getString(R.string.backup_password_too_short));
                return;
            }
            if (!password.equals(second.getText().toString())) {
                second.setError(getString(R.string.backup_password_mismatch));
                return;
            }
            accepted[0] = true;
            dialog.dismiss();
            runExport(uri, password);
        });
        dialog.setOnDismissListener(d -> {
            if (!accepted[0] && !isFinishing()) showMigrationDialog();
        });
    }

    private EditText passwordInput(String hint) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LauncherDialogs.styleContent(input);
        input.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return input;
    }

    private void runExport(Uri uri, String password) {
        Toast.makeText(this, R.string.backup_export_in_progress, Toast.LENGTH_SHORT).show();
        exporter.execute(() -> {
            try (OutputStream output = getContentResolver().openOutputStream(uri, "wt")) {
                if (output == null) throw new IllegalStateException("no output stream");
                LauncherBackupExporter.export(this, output, password);
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) showExportSuccess();
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    Toast.makeText(this, getString(R.string.backup_export_failed,
                            error.getMessage()), Toast.LENGTH_LONG).show();
                    showMigrationDialog();
                });
            }
        });
    }

    private void showExportSuccess() {
        boolean[] handled = {false};
        CustomAlertDialog dialog = new CustomAlertDialog(this)
                .setTitleText(getString(R.string.backup_export_success_title))
                .setMessage(getString(R.string.backup_export_success_message))
                .setBlurBackground(true)
                .setNegativeButton(getString(R.string.close), v -> {
                    handled[0] = true;
                    finish();
                })
                .setPositiveButton(getString(R.string.brand_migration_download), v -> {
                    handled[0] = true;
                    finishingChoice = true;
                    BrandMigrationChecker.suppressAutoPrompt(this);
                    UpdateDetailsActivity.start(this, releaseTitle, releaseNotes, releaseUrl,
                            releaseSize, false, expectedPackage, true);
                    finish();
                });
        dialog.setOnDismissListener(d -> {
            if (!handled[0] && !finishingChoice && !isFinishing()) finish();
        });
        dialog.show();
    }
}
