package id.masfadhlan.liveearth;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Downloads NOAA/NESDIS GMGSI (Global Mosaic of Geostationary Satellite Imagery) longwave
 * infrared from NOAA nowCOAST, hourly, and turns it into a cloud map. No key needed.
 */
final class CloudFetcher {
    private CloudFetcher() {}

    interface Done { void onClouds(boolean updated); }

    static final String URL_IR = "https://nowcoast.noaa.gov/geoserver/satellite/wms"
            + "?SERVICE=WMS&VERSION=1.3.0&REQUEST=GetMap&LAYERS=global_longwave_imagery_mosaic"
            + "&STYLES=&CRS=CRS:84&BBOX=-180,-90,180,90"
            + "&WIDTH=" + Store.CLOUD_W + "&HEIGHT=" + Store.CLOUD_H
            + "&FORMAT=image/png&TRANSPARENT=true";

    static final long WIFI_INTERVAL = 3600_000L;         // hourly on Wi-Fi (~4-6 MB at 4096 px)
    static final long CELL_INTERVAL = 3 * 3600_000L;     // every 3 h on mobile data (if allowed)
    static final long RETRY_AFTER_FAIL = 15 * 60_000L;

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static volatile boolean running;

    /** Is a download due now, given the network type and the user's setting? */
    static boolean due(Context c) {
        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
        if (nc == null || !nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false;
        boolean unmetered = nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
        if (!unmetered && !Store.cellular(c)) return false;
        long now = System.currentTimeMillis();
        if (now - Store.cloudTried(c) < RETRY_AFTER_FAIL) return false;
        return now - Store.cloudFetched(c) >= (unmetered ? WIFI_INTERVAL : CELL_INTERVAL);
    }

    /** Download and process in the background; calls back on the main thread. */
    static void fetch(Context context, Done done) {
        Context c = context.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        if (running) { main.post(() -> done.onClouds(false)); return; }
        running = true;
        EXEC.execute(() -> {
            boolean ok = false;
            String err = "";
            String frame = "";
            c.getSharedPreferences("liveearth", Context.MODE_PRIVATE).edit()
                    .putLong("cloudTried", System.currentTimeMillis()).apply();
            try {
                HttpURLConnection con = (HttpURLConnection) new URL(URL_IR).openConnection();
                con.setConnectTimeout(20_000);
                con.setReadTimeout(60_000);
                con.setRequestProperty("User-Agent", "LiveEarthWallpaper/1.8 (personal Android wallpaper)");
                int code = con.getResponseCode();
                String type = con.getContentType();
                String warning = con.getHeaderField("Warning");
                if (code != 200 || type == null || !type.startsWith("image/")) {
                    throw new Exception("HTTP " + code + " " + type);
                }
                // static map first (used near the poles), while memory is still free
                byte[] fallback = staticClouds(c);
                byte[] png;
                try (InputStream in = con.getInputStream()) { png = readAll(in); }
                frame = frameTime(warning);

                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inPreferredConfig = Bitmap.Config.ARGB_8888;
                o.inPremultiplied = false;
                o.inScaled = false;
                Bitmap bmp = BitmapFactory.decodeByteArray(png, 0, png.length, o);
                png = null;
                if (bmp == null) throw new Exception("gambar tidak terbaca");
                if (bmp.getWidth() != Store.CLOUD_W || bmp.getHeight() != Store.CLOUD_H) {
                    Bitmap s = Bitmap.createScaledBitmap(bmp, Store.CLOUD_W, Store.CLOUD_H, true);
                    bmp.recycle();
                    bmp = s;
                }
                final Bitmap src = bmp;
                byte[] clouds;
                try {
                    // row by row: the full image is never copied into a second array
                    clouds = CloudProcessor.process(
                            (y, dst) -> src.getPixels(dst, 0, Store.CLOUD_W, 0, y, Store.CLOUD_W, 1),
                            Store.CLOUD_W, Store.CLOUD_H, fallback);
                } finally {
                    src.recycle();
                }
                File tmp = new File(c.getFilesDir(), "clouds_live.tmp");
                try (FileOutputStream out = new FileOutputStream(tmp)) { out.write(clouds); }
                if (!tmp.renameTo(Store.cloudFile(c))) throw new Exception("gagal menyimpan");
                ok = true;
            } catch (Throwable e) {
                Log.w("LiveEarth", "clouds failed", e);
                err = String.valueOf(e.getMessage());
            }
            android.content.SharedPreferences.Editor ed =
                    c.getSharedPreferences("liveearth", Context.MODE_PRIVATE).edit().putString("cloudError", err);
            if (ok) ed.putLong("cloudFetched", System.currentTimeMillis()).putString("cloudFrame", frame);
            ed.apply();
            running = false;
            final boolean updated = ok;
            main.post(() -> done.onClouds(updated));
        });
    }

    /** The static cloud map at CLOUD_W x CLOUD_H, used where no satellite sees (poles). */
    private static byte[] staticClouds(Context c) {
        try (InputStream in = c.getAssets().open("clouds.jpg")) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = Math.max(1, 4096 / Store.CLOUD_W);
            Bitmap b = BitmapFactory.decodeStream(in, null, o);
            if (b == null) return null;
            if (b.getWidth() != Store.CLOUD_W) {
                Bitmap s = Bitmap.createScaledBitmap(b, Store.CLOUD_W, Store.CLOUD_H, true);
                b.recycle();
                b = s;
            }
            int w = Store.CLOUD_W, h = Store.CLOUD_H;
            int[] row = new int[w];
            byte[] out = new byte[w * h];
            for (int y = 0; y < h; y++) {
                b.getPixels(row, 0, w, 0, y, w, 1);
                for (int x = 0; x < w; x++) {
                    // same contrast curve the shader applies to the static map: smoothstep(.12,.85)
                    float v = ((row[x] >> 16) & 255) / 255f;
                    float t = Math.min(1f, Math.max(0f, (v - .12f) / .73f));
                    out[y * w + x] = (byte) Math.round(t * t * (3 - 2 * t) * 255f);
                }
            }
            b.recycle();
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    /** GeoServer says which hour it served in a Warning header: "... time=2026-12-02T12:00:00.000Z ..." */
    static String frameTime(String warning) {
        if (warning == null) return "";
        Matcher m = Pattern.compile("time=(\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d)").matcher(warning);
        return m.find() ? m.group(1) + "Z" : "";
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream(1 << 20);
        byte[] buf = new byte[1 << 16];
        int r;
        while ((r = in.read(buf)) > 0) bo.write(buf, 0, r);
        return bo.toByteArray();
    }
}
