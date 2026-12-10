package local.airgesture;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.TreeSet;

/**
 * User-configurable allow-list of packages that may receive injected swipes.
 * Persisted in SharedPreferences; the default first-run list contains only hongguo,
 * which is the one app validated on-device. The same set gates two runtime paths:
 * the camera service only binds while an allowed package is foregrounded, and the
 * accessibility service re-checks it before every injected swipe. The pure
 * membership test is Android-free so it is covered by JVM unit tests.
 */
public final class AppScope {
    private static final String PREFS_NAME = "air_gesture_scope";
    private static final String KEY_PACKAGES = "allowed_packages";

    public static final String PKG_HONGGUO = "com.phoenix.read";
    // Douyin's package is confirmed from on-device logs. Bilibili/XHS package names
    // are common-knowledge values used only to pin the "recommended" section; the
    // picker lists real installed apps from PackageManager, so a wrong constant only
    // affects pinning, never the actual installed-app list.
    public static final String PKG_DOUYIN = "com.ss.android.ugc.aweme";
    public static final String PKG_BILIBILI = "tv.danmaku.bili";
    public static final String PKG_XIAOHONGSHU = "com.xingin.xhs";

    /** Apps pinned to the top of the picker when installed. */
    public static final Set<String> RECOMMENDED = new LinkedHashSet<>(java.util.Arrays.asList(
            PKG_HONGGUO, PKG_DOUYIN, PKG_BILIBILI, PKG_XIAOHONGSHU));

    private final SharedPreferences prefs;

    public AppScope(Context context) {
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        if (!prefs.contains(KEY_PACKAGES)) {
            Set<String> defaults = new HashSet<>();
            defaults.add(PKG_HONGGUO);
            prefs.edit().putStringSet(KEY_PACKAGES, defaults).apply();
        }
    }

    /** Sorted snapshot of the allowed packages, stable for UI display. */
    public Set<String> getPackages() {
        return new TreeSet<>(prefs.getStringSet(KEY_PACKAGES, new HashSet<>()));
    }

    public void add(String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return;
        }
        Set<String> current = getPackages();
        if (current.add(packageName)) {
            prefs.edit().putStringSet(KEY_PACKAGES, current).apply();
        }
    }

    public void remove(String packageName) {
        Set<String> current = getPackages();
        if (current.remove(packageName)) {
            prefs.edit().putStringSet(KEY_PACKAGES, current).apply();
        }
    }

    public boolean allows(String packageName) {
        return isAllowed(getPackages(), packageName);
    }

    /** Pure membership gate; null/blank packages and an empty list never pass. */
    public static boolean isAllowed(Set<String> allowedPackages, String packageName) {
        return packageName != null && !packageName.isEmpty()
                && allowedPackages != null && allowedPackages.contains(packageName);
    }
}
