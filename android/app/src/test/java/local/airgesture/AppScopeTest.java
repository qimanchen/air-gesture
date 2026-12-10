package local.airgesture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Pure-JVM checks for the allow-list membership gate. The SharedPreferences-backed
 * instance methods are Android assembly and verified on-device; only the static,
 * Android-free decision logic and the recommended constants are unit-tested here.
 */
public class AppScopeTest {

    private static Set<String> setOf(String... packages) {
        return new HashSet<>(Arrays.asList(packages));
    }

    @Test
    public void allowsAListedPackage() {
        assertTrue(AppScope.isAllowed(setOf(AppScope.PKG_HONGGUO, AppScope.PKG_DOUYIN),
                AppScope.PKG_HONGGUO));
    }

    @Test
    public void rejectsAnUnlistedPackage() {
        assertFalse(AppScope.isAllowed(setOf(AppScope.PKG_HONGGUO), AppScope.PKG_DOUYIN));
    }

    @Test
    public void rejectsNullAndBlankPackage() {
        Set<String> allowed = setOf(AppScope.PKG_HONGGUO);
        assertFalse(AppScope.isAllowed(allowed, null));
        assertFalse(AppScope.isAllowed(allowed, ""));
    }

    @Test
    public void rejectsNullOrEmptyAllowList() {
        assertFalse(AppScope.isAllowed(null, AppScope.PKG_HONGGUO));
        assertFalse(AppScope.isAllowed(Collections.emptySet(), AppScope.PKG_HONGGUO));
    }

    @Test
    public void recommendedPinsTheFourTargetApps() {
        assertTrue(AppScope.RECOMMENDED.contains(AppScope.PKG_HONGGUO));
        assertTrue(AppScope.RECOMMENDED.contains(AppScope.PKG_DOUYIN));
        assertTrue(AppScope.RECOMMENDED.contains(AppScope.PKG_BILIBILI));
        assertTrue(AppScope.RECOMMENDED.contains(AppScope.PKG_XIAOHONGSHU));
        assertEquals(4, AppScope.RECOMMENDED.size());
    }

    @Test
    public void hongguoIsTheDefaultFirstRunAnchor() {
        // The default allow-list is built around this exact package name.
        assertEquals("com.phoenix.read", AppScope.PKG_HONGGUO);
    }
}
