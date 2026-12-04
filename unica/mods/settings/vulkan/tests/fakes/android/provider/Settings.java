/* SPDX-License-Identifier: GPL-3.0-or-later */
package android.provider;
import android.content.ContentResolver;
import java.util.Map;
import java.util.HashMap;
public final class Settings {
    public static final class Secure {
        public static final Map<Integer,String> values = new HashMap<>();
        public static boolean fail;
        public static int readUser = -1;
        public static String getStringForUser(ContentResolver resolver, String key, int user) {
            if (!"unica_vulkan_excluded_apps".equals(key)) throw new AssertionError(key);
            if (fail) throw new SecurityException("test provider unavailable");
            readUser = user;
            return values.get(user);
        }
    }
}
