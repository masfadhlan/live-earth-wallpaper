package id.masfadhlan.liveearth;

import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.service.wallpaper.WallpaperService;
import android.view.SurfaceHolder;

import static id.masfadhlan.liveearth.EarthRenderer.*;

/**
 * Live wallpaper that draws the Earth with OpenGL ES 2.
 * Lock screen shows a close-up; unlocking zooms out to the whole globe (iPhone-style).
 */
public class EarthWallpaperService extends WallpaperService {

    @Override
    public Engine onCreateEngine() {
        return new GLEngine();
    }

    class GLEngine extends Engine {
        private static final long REFRESH_MS = 30_000;
        private static final long WAKE_MS = 1100;    // zoom-in when the screen turns on
        private static final long UNLOCK_MS = 1300;  // zoom-out after unlocking

        private WallpaperGLSurfaceView glView;
        private EarthRenderer renderer;
        private boolean visible;
        private boolean pendingWake;   // screen went off; play the zoom-in on the next wake
        private long seenCloudFetched = -1;
        private boolean seenCloudsUsable;

        private static final long LOCATION_INTERVAL = 30 * 60_000L;
        private final Runnable maybeUpdate = this::maybeUpdate;

        /** Pick up changes made by the settings screen, expire stale live clouds. */
        private void syncFromStore() {
            Context c = EarthWallpaperService.this;
            renderer.setLocation(Store.lat(c), Store.lon(c));
            renderer.setClockCenter(Store.clockCenter(c));
            long f = Store.cloudFetched(c);
            boolean usable = Store.liveCloudsUsable(c);
            if (f != seenCloudFetched || usable != seenCloudsUsable) {
                if (seenCloudFetched != -1) renderer.requestCloudReload();
                seenCloudFetched = f;
                seenCloudsUsable = usable;
            }
        }

        /** Refresh location (every 30 min) and satellite clouds (hourly on Wi-Fi) when due. */
        private void maybeUpdate() {
            if (isPreview()) return;
            Context c = EarthWallpaperService.this;
            long now = System.currentTimeMillis();
            if (Locator.hasPermission(c) && now - Store.locTried(c) > LOCATION_INTERVAL) {
                Locator.update(c, changed -> { if (changed) { syncFromStore(); requestRender(); } });
            }
            if (CloudFetcher.due(c)) {
                CloudFetcher.fetch(c, updated -> { if (updated) { syncFromStore(); requestRender(); } });
            }
        }
        private final Handler handler = new Handler(Looper.getMainLooper());

        private final Runnable tick = new Runnable() {
            @Override public void run() {
                if (glView != null) glView.requestRender();
                handler.postDelayed(this, REFRESH_MS);
            }
        };
        private final Runnable stopAnim = () -> {
            if (glView != null) glView.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
        };

        private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                String a = i.getAction();
                if (a == null || renderer == null) return;
                switch (a) {
                    case Intent.ACTION_SCREEN_OFF:
                        // Pre-draw the first frame of the wake-up zoom now, while the GPU is idle,
                        // so the lock screen shows it instantly when the screen turns back on.
                        handler.removeCallbacks(stopAnim);
                        glView.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
                        renderer.setPose(WAKE);
                        pendingWake = true;
                        glView.requestRender();
                        break;
                    case Intent.ACTION_SCREEN_ON:
                        if (isLocked()) startWakeZoom();
                        else { pendingWake = false; renderer.setPose(HOME); requestRender(); }
                        break;
                    case Intent.ACTION_USER_PRESENT:
                        pendingWake = false;
                        renderer.animateTo(HOME, UNLOCK_MS);
                        runAnimation(UNLOCK_MS);
                        // after the unlock zoom, so downloads/processing never stutter the animation
                        handler.removeCallbacks(maybeUpdate);
                        handler.postDelayed(maybeUpdate, UNLOCK_MS + 1500);
                        break;
                }
            }
        };

        /** GLSurfaceView that draws into the wallpaper's surface instead of a window. */
        class WallpaperGLSurfaceView extends GLSurfaceView {
            WallpaperGLSurfaceView(Context context) { super(context); }
            @Override public SurfaceHolder getHolder() { return getSurfaceHolder(); }
            void destroy() { super.onDetachedFromWindow(); }
        }

        private boolean isLocked() {
            KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
            return km != null && km.isKeyguardLocked();
        }

        private void requestRender() {
            if (glView != null && visible) glView.requestRender();
        }

        /** Zoom in on the lock screen; triggered by whichever comes first: SCREEN_ON or becoming visible. */
        private void startWakeZoom() {
            if (!pendingWake) return;
            pendingWake = false;
            renderer.animateFromTo(WAKE, LOCK, WAKE_MS);
            runAnimation(WAKE_MS);
        }

        private void runAnimation(long ms) {
            if (glView == null) return;
            handler.removeCallbacks(stopAnim);
            glView.setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
            handler.postDelayed(stopAnim, ms + 600);  // margin: the clock starts at the first drawn frame
        }

        @Override
        public void onCreate(SurfaceHolder surfaceHolder) {
            super.onCreate(surfaceHolder);
            renderer = new EarthRenderer(EarthWallpaperService.this);
            seenCloudFetched = Store.cloudFetched(EarthWallpaperService.this);
            seenCloudsUsable = Store.liveCloudsUsable(EarthWallpaperService.this);
            if (!isPreview() && isLocked()) renderer.setPose(LOCK);

            glView = new WallpaperGLSurfaceView(EarthWallpaperService.this);
            glView.setEGLContextClientVersion(3);   // ES 3: ETC2 textures, derivatives
            glView.setPreserveEGLContextOnPause(true);
            glView.setRenderer(renderer);
            glView.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);

            if (!isPreview()) {
                IntentFilter f = new IntentFilter();
                f.addAction(Intent.ACTION_SCREEN_ON);
                f.addAction(Intent.ACTION_SCREEN_OFF);
                f.addAction(Intent.ACTION_USER_PRESENT);
                if (Build.VERSION.SDK_INT >= 33) {
                    registerReceiver(screenReceiver, f, Context.RECEIVER_EXPORTED);
                } else {
                    registerReceiver(screenReceiver, f);
                }
            }
        }

        @Override
        public void onVisibilityChanged(boolean isVisible) {
            super.onVisibilityChanged(isVisible);
            visible = isVisible;
            if (glView == null) return;
            handler.removeCallbacks(tick);
            // The GL surface and textures are kept alive while hidden (no onPause), so showing the
            // wallpaper again is instant. Nothing is drawn while hidden, so this costs no battery.
            if (isVisible) {
                syncFromStore();
                if (isLocked()) startWakeZoom();
                else { handler.removeCallbacks(maybeUpdate); handler.postDelayed(maybeUpdate, 3000); }
                glView.requestRender();
                handler.postDelayed(tick, REFRESH_MS);
            }
        }

        @Override
        public void onDestroy() {
            handler.removeCallbacks(tick);
            handler.removeCallbacks(stopAnim);
            handler.removeCallbacks(maybeUpdate);
            if (!isPreview()) {
                try { unregisterReceiver(screenReceiver); } catch (Exception ignored) { }
            }
            if (glView != null) glView.destroy();
            super.onDestroy();
        }
    }
}
