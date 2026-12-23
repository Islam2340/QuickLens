package com.quicklens.app;

import android.content.Context;
import android.content.SharedPreferences;

public class Prefs {
    public static final String ACTION_RELOAD_SETTINGS = "com.quicklens.app.ACTION_RELOAD_SETTINGS";
    public static final String ACTION_START_LIVE_TRANSLATE = "com.quicklens.app.ACTION_START_LIVE_TRANSLATE";
    public static final String ACTION_STOP_LIVE_TRANSLATE = "com.quicklens.app.ACTION_STOP_LIVE_TRANSLATE";
    private static final String NAME = "quicklens_prefs";

    public static final String KEY_ZONE_ENABLED = "zone_enabled";
    public static final String KEY_ZONE_WIDTH = "zone_width_dp";
    public static final String KEY_ZONE_HEIGHT = "zone_height_dp";
    public static final String KEY_ZONE_VISIBLE = "zone_visible";
    public static final String KEY_VOL_UP_DOUBLE = "vol_up_double";
    public static final String KEY_VOL_DOWN_DOUBLE = "vol_down_double";
    public static final String KEY_VOL_BOTH = "vol_both";

    public static final String KEY_LEFT_ENABLED = "left_enabled";
    public static final String KEY_LEFT_WIDTH = "left_width_dp";
    public static final String KEY_LEFT_HEIGHT = "left_height_dp";
    public static final String KEY_LEFT_PKG = "left_pkg";
    public static final String KEY_LEFT_LABEL = "left_label";

    public static final String KEY_RIGHT_ENABLED = "right_enabled";
    public static final String KEY_RIGHT_WIDTH = "right_width_dp";
    public static final String KEY_RIGHT_HEIGHT = "right_height_dp";
    public static final String KEY_RIGHT_PKG = "right_pkg";
    public static final String KEY_RIGHT_LABEL = "right_label";

    public static final String KEY_SOURCE_LANG = "source_lang";
    public static final String KEY_PREFER_OFFLINE = "prefer_offline";

    public static SharedPreferences get(Context ctx) {
        return ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public static boolean isZoneEnabled(Context ctx) { return get(ctx).getBoolean(KEY_ZONE_ENABLED, true); }
    public static int getZoneWidthDp(Context ctx) { return get(ctx).getInt(KEY_ZONE_WIDTH, 130); }
    public static int getZoneHeightDp(Context ctx) { return get(ctx).getInt(KEY_ZONE_HEIGHT, 26); }
    public static boolean isZoneVisible(Context ctx) { return get(ctx).getBoolean(KEY_ZONE_VISIBLE, false); }
    public static boolean isVolUpDouble(Context ctx) { return get(ctx).getBoolean(KEY_VOL_UP_DOUBLE, false); }
    public static boolean isVolDownDouble(Context ctx) { return get(ctx).getBoolean(KEY_VOL_DOWN_DOUBLE, false); }
    public static boolean isVolBoth(Context ctx) { return get(ctx).getBoolean(KEY_VOL_BOTH, false); }

    public static boolean isLeftEnabled(Context ctx) { return get(ctx).getBoolean(KEY_LEFT_ENABLED, false); }
    public static int getLeftWidthDp(Context ctx) { return get(ctx).getInt(KEY_LEFT_WIDTH, 75); }
    public static int getLeftHeightDp(Context ctx) { return get(ctx).getInt(KEY_LEFT_HEIGHT, 26); }
    public static String getLeftPkg(Context ctx) { return get(ctx).getString(KEY_LEFT_PKG, ""); }
    public static String getLeftLabel(Context ctx) { return get(ctx).getString(KEY_LEFT_LABEL, ""); }

    public static boolean isRightEnabled(Context ctx) { return get(ctx).getBoolean(KEY_RIGHT_ENABLED, false); }
    public static int getRightWidthDp(Context ctx) { return get(ctx).getInt(KEY_RIGHT_WIDTH, 75); }
    public static int getRightHeightDp(Context ctx) { return get(ctx).getInt(KEY_RIGHT_HEIGHT, 26); }
    public static String getRightPkg(Context ctx) { return get(ctx).getString(KEY_RIGHT_PKG, ""); }
    public static String getRightLabel(Context ctx) { return get(ctx).getString(KEY_RIGHT_LABEL, ""); }

    public static String getSourceLang(Context ctx) { return get(ctx).getString(KEY_SOURCE_LANG, "auto"); }
    public static void setSourceLang(Context ctx, String lang) { get(ctx).edit().putString(KEY_SOURCE_LANG, lang).apply(); }

    public static boolean isPreferOffline(Context ctx) { return get(ctx).getBoolean(KEY_PREFER_OFFLINE, false); }
}
