package moe.frisk.myhooks.extlink;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import moe.frisk.myhooks.HookPreferences;

public final class ExternalLinkConfig {
    public static final String KEY = "external_link_new_task";
    static final Uri URI = Uri.parse("content://moe.frisk.myhooks.extlink/selection");
    static final String PACKAGES = "packages";
    private static final Set<String> DEFAULT = Collections.singleton("com.twitter.android");

    private ExternalLinkConfig() {}

    private static SharedPreferences prefs(Context context) {
        return HookPreferences.localPreferences(context.createDeviceProtectedStorageContext(), KEY);
    }

    public static synchronized boolean enabled(Context context) {
        return prefs(context).getBoolean("enabled", true);
    }

    public static synchronized void setEnabled(Context context, boolean enabled) {
        if (prefs(context).edit().putBoolean("enabled", enabled).commit()) notifyHosts(context);
    }

    static Set<String> packages(Context context) {
        return new HashSet<>(prefs(context).getStringSet(PACKAGES, DEFAULT));
    }

    public static int selectedCount(Context context) {
        return prefs(context).getStringSet(PACKAGES, DEFAULT).size();
    }

    static boolean save(Context context, Set<String> packages) {
        boolean saved = prefs(context).edit().putStringSet(PACKAGES, new HashSet<>(packages)).commit();
        if (saved) notifyHosts(context);
        return saved;
    }

    static Bundle snapshot(Context context) {
        Bundle bundle = new Bundle();
        bundle.putStringArrayList(PACKAGES, enabled(context)
            ? new ArrayList<>(packages(context)) : new ArrayList<>());
        return bundle;
    }

    private static void notifyHosts(Context context) {
        context.getContentResolver().notifyChange(URI, null, 0);
    }
}
