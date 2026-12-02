package id.masfadhlan.liveearth;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/** Approximate (network) location, saved to Store. Never uses GPS continuously. */
final class Locator {
    private Locator() {}

    interface Done { void onLocation(boolean changed); }

    static boolean hasPermission(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** Ask the system for a fresh coarse location; calls back on the main thread. */
    @SuppressWarnings({"MissingPermission", "deprecation"})
    static void update(Context context, Done done) {
        Context c = context.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        if (!hasPermission(c)) { main.post(() -> done.onLocation(false)); return; }
        Store.markLocTried(c);
        LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) { main.post(() -> done.onLocation(false)); return; }

        final boolean[] finished = {false};
        java.util.function.Consumer<Location> finish = loc -> {
            if (finished[0]) return;
            finished[0] = true;
            boolean changed = false;
            if (loc != null) {
                // Round to ~1 km: plenty for a globe, and less precise than needed to identify a home
                double la = Math.round(loc.getLatitude() * 100) / 100.0;
                double lo = Math.round(loc.getLongitude() * 100) / 100.0;
                changed = Math.abs(la - Store.lat(c)) > 0.05 || Math.abs(lo - Store.lon(c)) > 0.05;
                Store.saveLocation(c, la, lo);
            }
            done.onLocation(changed);
        };

        try {
            // Quick answer from any cached fix that is less than 2 hours old
            Location best = null;
            for (String p : lm.getProviders(true)) {
                Location l = lm.getLastKnownLocation(p);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            }
            boolean recent = best != null && System.currentTimeMillis() - best.getTime() < 2 * 3600_000L;

            String provider = null;
            if (Build.VERSION.SDK_INT >= 31 && lm.isProviderEnabled(LocationManager.FUSED_PROVIDER)) {
                provider = LocationManager.FUSED_PROVIDER;
            } else if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                provider = LocationManager.NETWORK_PROVIDER;
            }
            if (provider == null) { finish.accept(recent ? best : null); return; }

            final Location fallback = best;
            main.postDelayed(() -> finish.accept(fallback), 20_000);   // give up after 20 s
            if (Build.VERSION.SDK_INT >= 30) {
                lm.getCurrentLocation(provider, new CancellationSignal(), c.getMainExecutor(),
                        l -> finish.accept(l != null ? l : fallback));
            } else {
                lm.requestSingleUpdate(provider, new LocationListener() {
                    @Override public void onLocationChanged(Location l) { finish.accept(l); }
                    @Override public void onStatusChanged(String p, int s, Bundle e) {}
                    @Override public void onProviderEnabled(String p) {}
                    @Override public void onProviderDisabled(String p) {}
                }, Looper.getMainLooper());
            }
        } catch (Exception e) {
            // SecurityException when the system does not allow location from the background
            Log.w("LiveEarth", "location failed", e);
            finish.accept(null);
        }
    }
}
