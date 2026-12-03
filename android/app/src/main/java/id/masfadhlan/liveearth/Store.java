package id.masfadhlan.liveearth;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;

/** Saved state shared by the wallpaper and the settings screen. */
final class Store {
    private Store() {}

    static final double DEFAULT_LAT = -7.2575, DEFAULT_LON = 112.7521;   // Surabaya
    static final int CLOUD_W = 4096, CLOUD_H = 2048;

    static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("liveearth", Context.MODE_PRIVATE);
    }

    static double lat(Context c) { return Double.longBitsToDouble(prefs(c).getLong("lat", Double.doubleToLongBits(DEFAULT_LAT))); }
    static double lon(Context c) { return Double.longBitsToDouble(prefs(c).getLong("lon", Double.doubleToLongBits(DEFAULT_LON))); }
    static long locTime(Context c) { return prefs(c).getLong("locTime", 0); }
    static long locTried(Context c) { return prefs(c).getLong("locTried", 0); }

    static void saveLocation(Context c, double lat, double lon) {
        prefs(c).edit()
                .putLong("lat", Double.doubleToLongBits(lat))
                .putLong("lon", Double.doubleToLongBits(lon))
                .putLong("locTime", System.currentTimeMillis())
                .apply();
    }
    static void markLocTried(Context c) { prefs(c).edit().putLong("locTried", System.currentTimeMillis()).apply(); }

    /** Processed live cloud map: CLOUD_W x CLOUD_H pixels, 2 bytes each (opacity, top height). */
    static File cloudFile(Context c) { return new File(c.getFilesDir(), "clouds_live3.bin"); }
    static long cloudFetched(Context c) { return prefs(c).getLong("cloudFetched", 0); }
    static String cloudFrame(Context c) { return prefs(c).getString("cloudFrame", ""); }
    static long cloudTried(Context c) { return prefs(c).getLong("cloudTried", 0); }
    static String cloudError(Context c) { return prefs(c).getString("cloudError", ""); }
    static boolean cellular(Context c) { return prefs(c).getBoolean("cellular", false); }
    static void setCellular(Context c, boolean on) { prefs(c).edit().putBoolean("cellular", on).apply(); }
    /** Lock-screen clock position on tablets in landscape: false = top-left, true = top-centre. */
    static boolean clockCenter(Context c) { return prefs(c).getBoolean("clockCenter", false); }
    static void setClockCenter(Context c, boolean on) { prefs(c).edit().putBoolean("clockCenter", on).apply(); }

    /** Live clouds are used only while reasonably fresh. */
    static boolean liveCloudsUsable(Context c) {
        return cloudFile(c).length() == 2L * CLOUD_W * CLOUD_H
                && System.currentTimeMillis() - cloudFetched(c) < 12L * 3600_000;
    }
}
