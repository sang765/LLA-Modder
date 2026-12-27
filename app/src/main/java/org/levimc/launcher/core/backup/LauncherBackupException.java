package org.levimc.launcher.core.backup;

public final class LauncherBackupException extends Exception {
    public enum Reason {
        INVALID_FORMAT,
        UNSUPPORTED_VERSION,
        WRONG_PASSWORD,
        CORRUPTED,
        TOO_LARGE
    }

    private final Reason reason;

    public LauncherBackupException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public LauncherBackupException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
