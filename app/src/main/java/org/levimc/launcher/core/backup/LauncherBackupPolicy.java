package org.levimc.launcher.core.backup;

public final class LauncherBackupPolicy {
    private static final String[] STORES = {"feature_settings", "theme_prefs",
            "personalization_prefs", "ui_prefs", "settings", "mod_menu_wind_appearance"};
    private static final String[] PATH_KEYS = {"bg_image_path", "bg_poster_path"};

    private LauncherBackupPolicy() {
    }

    public static String[] allowedStores() {
        return STORES.clone();
    }

    public static boolean allowedKey(String store, String key) {
        if (store == null || key == null) return false;
        if ("feature_settings".equals(store)) return "settings_json".equals(key);
        if ("theme_prefs".equals(store)) return "theme_mode".equals(key)
                || "schedule_start".equals(key) || "schedule_end".equals(key);
        if ("settings".equals(store)) return "language".equals(key);
        if ("mod_menu_wind_appearance".equals(store)) return true;
        if ("ui_prefs".equals(store)) return key.startsWith("base_mode_")
                || key.startsWith("base_color_") || key.startsWith("base_opacity_");
        if ("personalization_prefs".equals(store)) {
            if (isFileKey(store, key)) return true;
            if (key.startsWith("bgopt_")) return true;
            return switch (key) {
                case "accent_color", "wallpaper_accent_color", "wallpaper_accent_enabled",
                        "accent_color_light", "accent_color_dark", "bg_image_blur",
                        "bg_image_brightness", "nav_bar_position", "tab_swipe_nav",
                        "bg_animation", "bg_opacity", "seasonal_snowfall", "bg_media_type" -> true;
                default -> false;
            };
        }
        return false;
    }

    public static boolean isFileKey(String store, String key) {
        if (!"personalization_prefs".equals(store)) return false;
        for (String candidate : PATH_KEYS) if (candidate.equals(key)) return true;
        return false;
    }
}
