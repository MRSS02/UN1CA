/* SPDX-License-Identifier: GPL-3.0-or-later */
package android.provider;
import android.content.ContentResolver;
public final class Settings {
    public static final class Secure {
        public static String getStringForUser(ContentResolver resolver, String key, int user) { return null; }
    }
}
