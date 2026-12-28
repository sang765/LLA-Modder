package org.levimc.launcher.core.backup;

public final class LauncherBackupFormat {
    public static final int FORMAT_VERSION = 1;
    public static final String EXTENSION = ".llambackup";
    public static final String MIME_TYPE = "application/octet-stream";
    public static final String REBRAND_SOURCE_PACKAGE = "org.levimc.launcher";
    public static final int MAX_FILE_BYTES = 12 * 1024 * 1024;
    public static final int MAX_TOTAL_FILE_BYTES = 24 * 1024 * 1024;
    public static final int MAX_BACKUP_FILE_BYTES = 48 * 1024 * 1024;

    private LauncherBackupFormat() {
    }
}
