package org.levimc.launcher.util;

import androidx.annotation.Keep;

@Keep
public final class ProcessNameNative {
    static {
        System.loadLibrary("procname");
    }

    private ProcessNameNative() {
    }

    public static native String rename(String name);

    public static native boolean restore(String name);
}
