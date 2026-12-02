package id.masfadhlan.liveearth;

import android.content.Context;
import android.opengl.GLSurfaceView;
import android.os.Handler;
import android.os.Looper;
import android.service.wallpaper.WallpaperService;
import android.view.SurfaceHolder;

/** Live wallpaper that draws the Earth with OpenGL ES 2 and redraws every 30 s. */
public class EarthWallpaperService extends WallpaperService {

    @Override
    public Engine onCreateEngine() {
        return new GLEngine();
    }

    class GLEngine extends Engine {
        private static final long REFRESH_MS = 30_000;

        private WallpaperGLSurfaceView glView;
        private final Handler handler = new Handler(Looper.getMainLooper());
        private final Runnable tick = new Runnable() {
            @Override public void run() {
                if (glView != null) glView.requestRender();
                handler.postDelayed(this, REFRESH_MS);
            }
        };

        /** GLSurfaceView that draws into the wallpaper's surface instead of a window. */
        class WallpaperGLSurfaceView extends GLSurfaceView {
            WallpaperGLSurfaceView(Context context) { super(context); }
            @Override public SurfaceHolder getHolder() { return getSurfaceHolder(); }
            void destroy() { super.onDetachedFromWindow(); }
        }

        @Override
        public void onCreate(SurfaceHolder surfaceHolder) {
            super.onCreate(surfaceHolder);
            glView = new WallpaperGLSurfaceView(EarthWallpaperService.this);
            glView.setEGLContextClientVersion(2);
            glView.setPreserveEGLContextOnPause(true);
            glView.setRenderer(new EarthRenderer(EarthWallpaperService.this));
            glView.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
        }

        @Override
        public void onVisibilityChanged(boolean visible) {
            super.onVisibilityChanged(visible);
            if (glView == null) return;
            handler.removeCallbacks(tick);
            if (visible) {
                glView.onResume();
                glView.requestRender();
                handler.postDelayed(tick, REFRESH_MS);
            } else {
                glView.onPause();
            }
        }

        @Override
        public void onDestroy() {
            handler.removeCallbacks(tick);
            if (glView != null) glView.destroy();
            super.onDestroy();
        }
    }
}
