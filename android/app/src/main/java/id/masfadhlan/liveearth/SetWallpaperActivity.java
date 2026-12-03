package id.masfadhlan.liveearth;

import android.Manifest;
import android.app.Activity;
import android.app.WallpaperManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.DataInputStream;
import java.io.FileInputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Status and settings: location permission, live clouds, set wallpaper. */
public class SetWallpaperActivity extends Activity {
    private static final int REQ_LOC = 1, REQ_BG = 2;

    private TextView status;
    private ImageView cloudPreview;
    private Button btnLocation, btnBackground;
    private boolean busy;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int pad = dp(20);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, dp(36), pad, pad);
        root.setBackgroundColor(Color.BLACK);

        TextView title = text("Live Earth", 26, Color.WHITE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        status = text("", 15, 0xFFCCCCCC);
        status.setPadding(0, dp(12), 0, dp(12));
        root.addView(status);

        cloudPreview = new ImageView(this);
        cloudPreview.setAdjustViewBounds(true);
        cloudPreview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        root.addView(cloudPreview, new LinearLayout.LayoutParams(-1, -2));

        btnLocation = button("Izinkan lokasi", v -> requestPermissions(
                new String[]{Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOC));
        root.addView(btnLocation);

        btnBackground = button("Izinkan lokasi \"sepanjang waktu\" (agar wallpaper bisa memperbarui sendiri)",
                v -> requestBackgroundLocation());
        root.addView(btnBackground);

        root.addView(button("Perbarui lokasi & awan sekarang", v -> refreshNow()));

        Switch cell = new Switch(this);
        cell.setText("Unduh awan juga pakai data seluler (±4–6 MB tiap 3 jam)");
        cell.setTextColor(Color.WHITE);
        cell.setChecked(Store.cellular(this));
        cell.setPadding(0, dp(12), 0, dp(12));
        cell.setOnCheckedChangeListener((b, on) -> Store.setCellular(this, on));
        root.addView(cell);

        Switch clock = new Switch(this);
        clock.setText("Jam lock screen di tengah (tablet posisi lanskap). Matikan jika jam di kiri atas.");
        clock.setTextColor(Color.WHITE);
        clock.setChecked(Store.clockCenter(this));
        clock.setPadding(0, dp(12), 0, dp(12));
        clock.setOnCheckedChangeListener((b, on) -> Store.setClockCenter(this, on));
        root.addView(clock);

        root.addView(button("Pasang wallpaper", v -> openPicker()));

        TextView credit = text("Awan: NOAA/NESDIS GMGSI via nowCOAST (inframerah, tiap jam). "
                + "Peta: NASA Blue Marble & Black Marble. Awan statis: Solar System Scope (CC BY 4.0).", 12, 0xFF888888);
        credit.setPadding(0, dp(16), 0, 0);
        root.addView(credit);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.BLACK);
        sv.addView(root);
        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshUi();
    }

    private void refreshUi() {
        boolean loc = Locator.hasPermission(this);
        boolean bg = Build.VERSION.SDK_INT < 29
                || checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED;
        btnLocation.setVisibility(loc ? View.GONE : View.VISIBLE);
        btnBackground.setVisibility(loc && !bg ? View.VISIBLE : View.GONE);

        StringBuilder s = new StringBuilder();
        long lt = Store.locTime(this);
        s.append("📍 Lokasi: ").append(String.format(Locale.US, "%.2f, %.2f", Store.lat(this), Store.lon(this)));
        s.append(lt == 0 ? "  (default Surabaya)" : "  (diperbarui " + ago(lt) + ")");
        if (!loc) s.append("\n   Izin lokasi belum diberikan.");
        else if (!bg) s.append("\n   Wallpaper hanya bisa memperbarui lokasi saat aplikasi ini dibuka.");

        s.append("\n\n☁️ Awan: ");
        if (Store.liveCloudsUsable(this)) {
            String frame = Store.cloudFrame(this);
            s.append("LIVE dari satelit");
            if (!frame.isEmpty()) s.append(", citra jam ").append(localTime(frame));
            s.append(" (diunduh ").append(ago(Store.cloudFetched(this))).append(")");
        } else {
            s.append("statis (belum ada data satelit baru)");
        }
        String err = Store.cloudError(this);
        if (!err.isEmpty() && Store.cloudTried(this) > Store.cloudFetched(this)) {
            s.append("\n   Unduhan terakhir gagal: ").append(err);
        }
        s.append("\n   Otomatis tiap jam saat Wi-Fi").append(Store.cellular(this) ? ", tiap 3 jam saat data seluler." : ".");
        if (busy) s.append("\n\n⏳ Sedang memperbarui…");
        status.setText(s);
        showCloudPreview();
    }

    private void showCloudPreview() {
        if (!Store.liveCloudsUsable(this)) { cloudPreview.setImageDrawable(null); return; }
        try {
            int w = Store.CLOUD_W, h = Store.CLOUD_H, sw = 512, sh = 256, step = w / sw;
            byte[] data = new byte[2 * w * h];
            try (DataInputStream in = new DataInputStream(new FileInputStream(Store.cloudFile(this)))) { in.readFully(data); }
            int[] px = new int[sw * sh];
            for (int y = 0; y < sh; y++) for (int x = 0; x < sw; x++) {
                int v = data[2 * ((y * step) * w + x * step)] & 255;
                int base = 0xFF0A1A3A;   // dark blue "ocean" so white clouds stand out
                int r = ((base >> 16) & 255) + (255 - ((base >> 16) & 255)) * v / 255;
                int g = ((base >> 8) & 255) + (255 - ((base >> 8) & 255)) * v / 255;
                int b = (base & 255) + (255 - (base & 255)) * v / 255;
                px[y * sw + x] = 0xFF000000 | (r << 16) | (g << 8) | b;
            }
            cloudPreview.setImageBitmap(Bitmap.createBitmap(px, sw, sh, Bitmap.Config.ARGB_8888));
        } catch (Exception e) {
            cloudPreview.setImageDrawable(null);
        }
    }

    private void refreshNow() {
        if (busy) return;
        busy = true;
        refreshUi();
        final int[] pending = {2};
        Runnable one = () -> { if (--pending[0] == 0) { busy = false; } refreshUi(); };
        Locator.update(this, changed -> one.run());
        CloudFetcher.fetch(this, updated -> one.run());
    }

    private void requestBackgroundLocation() {
        if (Build.VERSION.SDK_INT < 29) return;
        Toast.makeText(this, "Pilih \"Izinkan sepanjang waktu\"", Toast.LENGTH_LONG).show();
        requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION}, REQ_BG);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == REQ_LOC && Locator.hasPermission(this)) refreshNow();
        refreshUi();
    }

    private void openPicker() {
        Intent i = new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER);
        i.putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                new ComponentName(this, EarthWallpaperService.class));
        try {
            startActivity(i);
        } catch (Exception e) {
            try {
                startActivity(new Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER));
            } catch (Exception e2) {
                Toast.makeText(this, "Buka Settings > Wallpaper > Live wallpaper > Live Earth",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    // ---- small helpers ----
    private static String ago(long t) {
        long m = Math.max(0, (System.currentTimeMillis() - t) / 60_000);
        if (m < 1) return "baru saja";
        if (m < 60) return m + " menit lalu";
        if (m < 48 * 60) return (m / 60) + " jam lalu";
        return (m / 1440) + " hari lalu";
    }

    private static String localTime(String utc) {   // "2026-12-02T12:00Z" -> "19:00"
        try {
            SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", Locale.US);
            in.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date d = in.parse(utc);
            return new SimpleDateFormat("HH:mm", Locale.US).format(d);
        } catch (Exception e) {
            return utc;
        }
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private Button button(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setGravity(Gravity.CENTER);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        b.setLayoutParams(lp);
        return b;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
