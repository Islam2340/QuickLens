package com.quicklens.app;

import android.content.Context;
import android.content.SharedPreferences;

public class Prefs {
    public static final String ACTION_RELOAD_SETTINGS = "com.quicklens.app.ACTION_RELOAD_SETTINGS";
    private static final String NAME = "quicklens_prefs";

    public static final String KEY_ZONE_ENABLED = "zone_enabled";
    public static final String KEY_ZONE_WIDTH = "zone_width_dp";
    public static final String KEY_ZONE_HEIGHT = "zone_height_dp";
    public static final String KEY_ZONE_VISIBLE = "zone_visible";
    public static final String KEY_VOL_UP_DOUBLE = "vol_up_double";
    public static final String KEY_VOL_DOWN_DOUBLE = "vol_down_double";
    public static final String KEY_VOL_BOTH = "vol_both";

    public static SharedPreferences get(Context ctx) {
        return ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public static boolean isZoneEnabled(Context ctx) {
        return get(ctx).getBoolean(KEY_ZONE_ENABLED, true);
    }

    public static int getZoneWidthDp(Context ctx) {
        return get(ctx).getInt(KEY_ZONE_WIDTH, 130);
    }

    public static int getZoneHeightDp(Context ctx) {
        return get(ctx).getInt(KEY_ZONE_HEIGHT, 26);
    }

    public static boolean isZoneVisible(Context ctx) {
        return get(ctx).getBoolean(KEY_ZONE_VISIBLE, false);
    }

    public static boolean isVolUpDouble(Context ctx) {
        return get(ctx).getBoolean(KEY_VOL_UP_DOUBLE, false);
    }

    public static boolean isVolDownDouble(Context ctx) {
        return get(ctx).getBoolean(KEY_VOL_DOWN_DOUBLE, false);
    }

    public static boolean isVolBoth(Context ctx) {
        return get(ctx).getBoolean(KEY_VOL_BOTH, false);
    }
}
