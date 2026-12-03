package id.masfadhlan.liveearth;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.GLUtils;
import android.util.Log;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** Draws the globe: real sun position, city lights at night, clouds. */
public class EarthRenderer implements GLSurfaceView.Renderer {

    // ===== Settings =====
    // Home screen: whole globe. Lock screen: close-up (like iPhone Astronomy).
    // Poses. Each is {size, x, y}: size = globe diameter as a fraction of the shorter screen side,
    // x/y = centre (0 = left/top, 1 = right/bottom). Portrait (phones, tablets held upright) and
    // landscape (tablets) have their own layouts; the lock-screen close-up leaves room for the clock.
    static final int HOME = 0, LOCK = 1, WAKE = 2;   // WAKE = start of the wake-up zoom-in
    private static final float[][] PORTRAIT = {
            {0.86f, 0.50f, 0.50f},
            {2.00f, 0.50f, 0.74f},
            {1.70f, 0.50f, 0.70f}};
    private static final float[][] LANDSCAPE = {           // clock at top-left
            {0.86f, 0.50f, 0.50f},
            {1.30f, 0.64f, 0.70f},    // shifted right and down: clock area (top-left) stays clear
            {1.12f, 0.63f, 0.67f}};
    private static final float[][] LANDSCAPE_CENTER = {    // clock at top-centre
            {0.86f, 0.50f, 0.50f},
            {1.30f, 0.50f, 0.86f},    // centred and low: top-centre stays clear
            {1.12f, 0.50f, 0.83f}};
    private volatile boolean clockCenter = false;
    public void setClockCenter(boolean c) { clockCenter = c; }
    static final float CLOUDS = 0.9f;      // 0 = none, 1 = full
    static final float RELIEF = 3.0f;      // mountain relief strength, 0 = flat
    // ====================

    private static final String TAG = "LiveEarth";
    private static final String[] TEX = {"day.jpg", "lights.jpg", "glow.jpg", "clouds.jpg", "height.jpg", "land.jpg"};
    private static final String[] SAMPLERS = {"dayT", "lightsT", "glowT", "cloudT", "heightT", "landT"};

    private static final String VS =
            "attribute vec2 p;varying vec2 uv;void main(){uv=p;gl_Position=vec4(p,0.,1.);}";

    private static final String FS =
            "precision highp float;\n" +
            "varying vec2 uv;\n" +
            "uniform sampler2D dayT, lightsT, glowT, cloudT, heightT, landT;\n" +
            "uniform float bump, cloudAmt, cloudLive;\n" +
            "uniform vec2 res; uniform float rad; uniform vec2 ctr;\n" +
            "uniform vec3 E, N, F, S;\n" +
            "const float PI = 3.14159265;\n" +
            "vec2 toUV(vec3 w){\n" +
            "  float la = asin(clamp(w.z,-1.,1.)), lo = atan(w.y,w.x);\n" +
            "  return vec2((lo+PI)/(2.*PI), (PI*.5-la)/PI);\n" +
            "}\n" +
            "void main(){\n" +
            "  vec2 px = (uv*.5+.5)*res;\n" +
            "  vec2 d = (px-ctr)/rad;\n" +
            "  float r = length(d);\n" +
            "  vec3 col = vec3(0.);\n" +
            "  float aa = 1.5/rad;\n" +
            "  if (r < 1.+aa) {\n" +
            "    float rr = min(r,1.);\n" +
            "    float z = sqrt(max(0.,1.-rr*rr));\n" +
            "    vec3 w = normalize(d.x*E + d.y*N + z*F);\n" +
            "    vec2 t = toUV(w);\n" +
            "    vec3 day = texture2D(dayT,t).rgb;\n" +
            "    float city = texture2D(lightsT,t).r;\n" +
            "    float glow = texture2D(glowT,t).r;\n" +
            "    float cl = texture2D(cloudT,t).r;\n" +
            "    cl = (cloudLive > .5 ? cl : smoothstep(.12,.85,cl))*cloudAmt*smoothstep(.97,.82,abs(w.z));\n" +
            "    float l = dot(w,S);\n" +
            "    // terrain relief: tilt the surface normal by the elevation gradient (stronger at low sun)\n" +
            "    vec3 eE = normalize(vec3(-w.y, w.x, 0.) + vec3(1e-5,0.,0.));\n" +
            "    vec3 eN = cross(w, eE);\n" +
            "    vec2 du = vec2(1.5/4096., 0.), dv = vec2(0., 1.5/2048.);\n" +
            "    float hE = texture2D(heightT,t+du).r, hW = texture2D(heightT,t-du).r;\n" +
            "    float hN = texture2D(heightT,t-dv).r, hS = texture2D(heightT,t+dv).r;\n" +
            "    float cosLat = max(sqrt(1.-w.z*w.z), .08);\n" +
            "    vec3 nrm = normalize(w - bump*((hE-hW)/cosLat*eE + (hN-hS)*eN));\n" +
            "    float ln = dot(nrm,S);\n" +
            "    // sun glint on open water\n" +
            "    float land = texture2D(landT,t).r;\n" +
            "    vec3 Hv = normalize(S + F);\n" +
            "    float sp = max(dot(w,Hv),0.);\n" +
            "    vec3 glint = vec3(1.,.92,.78)*(pow(sp,120.)*1.2 + pow(sp,14.)*.07)*(1.-land)*smoothstep(0.,.12,l);\n" +
            "    float dayAmt = smoothstep(-.06,.14,l);\n" +
            "    vec3 lit = day*(0.06 + 1.05*pow(max(ln,0.),.75)) + glint;\n" +
            "    vec3 twi = vec3(1.,.5,.2)*exp(-pow((l+.01)/.045,2.))*.10;\n" +
            "    vec3 nightBase = day*vec3(.03,.045,.12) + vec3(.003,.005,.018);\n" +
            "    float rnd = fract(sin(dot(floor(t*vec2(683.,341.)),vec2(12.9898,78.233)))*43758.55);\n" +
            "    float dark = smoothstep(.02,-.21,l);\n" +
            "    float on = smoothstep(rnd*.7, rnd*.7+.3, dark);\n" +
            "    vec3 lights = vec3(1.,.80,.48)*pow(city,1.15)*2.6*on\n" +
            "                + vec3(1.,.60,.26)*glow*glow*.75*dark;\n" +
            "    lights *= .45 + .55*smoothstep(0.,.35,z);\n" +
            "    float lamb = max(l,0.);\n" +
            "    vec3 cloudLit = vec3(1.,.99,.97)*(0.05 + 1.0*pow(lamb,.6));\n" +
            "    vec3 cloudNight = vec3(.075,.09,.135);   // faint, moonlit grey-blue like night photos from orbit\n" +
            "    vec3 surface = mix(nightBase, lit, dayAmt);\n" +
            "    vec3 cloudCol = mix(cloudNight, cloudLit, dayAmt) + vec3(1.,.55,.3)*exp(-pow(l/.06,2.))*.12;\n" +
            "    lights *= 1. - cl*.8;\n" +
            "    lights += vec3(1.,.55,.25)*glow*cl*.35*dark;   // city light glowing through cloud\n" +
            "    col = mix(surface, cloudCol, cl) + lights*(1.-dayAmt) + twi*(1.-dayAmt*.6)*(1.-cl*.5);\n" +
            "    float rim = pow(1.-z,2.5);\n" +
            "    col += vec3(.35,.6,1.)*rim*smoothstep(-.25,.35,l)*.9;\n" +
            "    col += vec3(.08,.12,.3)*rim*.25;\n" +
            "    col *= smoothstep(1.+aa,1.-aa,r);\n" +
            "  }\n" +
            "  if (r > 1.-aa) {\n" +
            "    vec3 w = normalize(d.x*E + d.y*N);\n" +
            "    float h = exp(-(r-1.)*28.)*smoothstep(-.35,.4,dot(w,S));\n" +
            "    col += vec3(.3,.55,1.)*h*.55*smoothstep(1.-aa,1.+aa,r);\n" +
            "  }\n" +
            "  gl_FragColor = vec4(col,1.);\n" +
            "}\n";

    private final Context context;
    private volatile double lat, lon;
    private volatile boolean reloadClouds = false;
    private boolean cloudsAreLive = false;
    private int cloudTex = 0;

    public void setLocation(double la, double lo) { lat = la; lon = lo; }
    /** Re-read the cloud map (live file or static asset) on the next frame. */
    public void requestCloudReload() { reloadClouds = true; }
    private int program;
    private int width = 1, height = 1;
    private final FloatBuffer quad;

    // Zoom animation state (set from the main thread, read on the GL thread)
    private volatile int fromPose = HOME, toPose = HOME;
    private volatile float[] fromVals = null;   // set when an animation starts mid-way from the current view
    private volatile long animStart = 0, animDur = 1;
    private volatile boolean startOnNextFrame = false;  // start the clock when a frame is actually drawn

    private float[] resolve(int pose) {
        return (width > height ? (clockCenter ? LANDSCAPE_CENTER : LANDSCAPE) : PORTRAIT)[pose];
    }

    /** Show a pose immediately, no animation. */
    public synchronized void setPose(int pose) {
        fromPose = toPose = pose; fromVals = null;
        startOnNextFrame = false; animDur = 1;
    }

    /** Animate from wherever the view is now to a pose. */
    public synchronized void animateTo(int pose, long durationMs) {
        fromVals = current(System.currentTimeMillis());
        toPose = pose;
        animStart = System.currentTimeMillis();
        animDur = Math.max(durationMs, 1);
        startOnNextFrame = true;
    }

    /** Jump to one pose, then animate to another. */
    public synchronized void animateFromTo(int from, int to, long durationMs) {
        fromPose = from; fromVals = null; toPose = to;
        animStart = System.currentTimeMillis();
        animDur = Math.max(durationMs, 1);
        startOnNextFrame = true;
    }

    /** {size, x, y} of the view right now; poses are resolved for the current orientation. */
    private float[] current(long now) {
        float t = Math.min(1f, Math.max(0f, (now - animStart) / (float) animDur));
        float e = t < .5f ? 4 * t * t * t : 1 - (float) Math.pow(-2 * t + 2, 3) / 2; // ease in-out cubic
        float[] a = fromVals != null ? fromVals : resolve(fromPose), b = resolve(toPose);
        if (t >= 1f) return b.clone();
        return new float[]{a[0] + (b[0] - a[0]) * e, a[1] + (b[1] - a[1]) * e, a[2] + (b[2] - a[2]) * e};
    }

    public EarthRenderer(Context context) {
        this.context = context.getApplicationContext();
        lat = Store.lat(this.context);
        lon = Store.lon(this.context);
        clockCenter = Store.clockCenter(this.context);
        float[] v = {-1, -1, 1, -1, -1, 1, 1, 1};
        quad = ByteBuffer.allocateDirect(v.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        quad.put(v).position(0);
    }

    @Override
    public void onSurfaceCreated(GL10 unused, EGLConfig config) {
        program = GLES20.glCreateProgram();
        GLES20.glAttachShader(program, compile(GLES20.GL_VERTEX_SHADER, VS));
        GLES20.glAttachShader(program, compile(GLES20.GL_FRAGMENT_SHADER, FS));
        GLES20.glLinkProgram(program);
        GLES20.glUseProgram(program);

        int[] maxSize = new int[1];
        GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, maxSize, 0);
        int[] ids = new int[TEX.length];
        GLES20.glGenTextures(TEX.length, ids, 0);
        cloudTex = ids[3];
        for (int i = 0; i < TEX.length; i++) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + i);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[i]);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            if (i == 3) {   // clouds: live satellite map if we have a fresh one
                GLES20.glUniform1i(GLES20.glGetUniformLocation(program, SAMPLERS[i]), i);
                uploadClouds(maxSize[0]);
                continue;
            }
            Bitmap bmp = load(TEX[i], maxSize[0]);
            if (bmp != null) {
                if (i == 0) {
                    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0);
                } else {
                    uploadLuminance(bmp);
                }
                bmp.recycle();
            }
            GLES20.glUniform1i(GLES20.glGetUniformLocation(program, SAMPLERS[i]), i);
        }
    }

    /** Upload the live cloud file if usable, otherwise the static asset. Texture unit 3 must be bound. */
    private void uploadClouds(int maxSize) {
        cloudsAreLive = false;
        if (Store.liveCloudsUsable(context)) {
            try {
                byte[] data = new byte[Store.CLOUD_W * Store.CLOUD_H];
                try (java.io.DataInputStream in = new java.io.DataInputStream(
                        new java.io.FileInputStream(Store.cloudFile(context)))) { in.readFully(data); }
                ByteBuffer buf = ByteBuffer.allocateDirect(data.length);
                buf.put(data).position(0);
                GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1);
                GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, Store.CLOUD_W, Store.CLOUD_H, 0,
                        GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, buf);
                cloudsAreLive = true;
                return;
            } catch (Exception e) {
                Log.w(TAG, "live clouds unreadable, using static", e);
            }
        }
        Bitmap bmp = load("clouds.jpg", maxSize);
        if (bmp != null) { uploadLuminance(bmp); bmp.recycle(); }
    }

    /** Upload only the red channel of a grayscale bitmap (1 byte per pixel instead of 4). */
    private static void uploadLuminance(Bitmap bmp) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        ByteBuffer rgba = ByteBuffer.allocateDirect(w * h * 4);
        bmp.copyPixelsToBuffer(rgba);
        rgba.position(0);
        ByteBuffer lum = ByteBuffer.allocateDirect(w * h);
        for (int k = 0, n = w * h; k < n; k++) lum.put(k, rgba.get(k * 4));
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, w, h, 0,
                GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, lum);
    }

    private Bitmap load(String name, int maxSize) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in = context.getAssets().open(name)) { BitmapFactory.decodeStream(in, null, o); }
            int sample = 1;
            while (o.outWidth / sample > maxSize) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            o.inScaled = false;
            try (InputStream in = context.getAssets().open(name)) { return BitmapFactory.decodeStream(in, null, o); }
        } catch (Exception e) {
            Log.e(TAG, "Failed to load " + name, e);
            return null;
        }
    }

    private static int compile(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) Log.e(TAG, "Shader error: " + GLES20.glGetShaderInfoLog(s));
        return s;
    }

    @Override
    public void onSurfaceChanged(GL10 unused, int w, int h) {
        width = Math.max(w, 1);
        height = Math.max(h, 1);
        GLES20.glViewport(0, 0, width, height);
    }

    @Override
    public void onDrawFrame(GL10 unused) {
        GLES20.glUseProgram(program);
        if (reloadClouds) {
            reloadClouds = false;
            int[] maxSize = new int[1];
            GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, maxSize, 0);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE3);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, cloudTex);
            uploadClouds(maxSize[0]);
        }
        double la = Math.toRadians(lat), lo = Math.toRadians(lon);
        double[] sun = subsolar(System.currentTimeMillis());

        u2("res", width, height);
        long now = System.currentTimeMillis();
        if (startOnNextFrame) { animStart = now; startOnNextFrame = false; }
        float[] v = current(now);
        u1("rad", Math.min(width, height * 0.95f) * v[0] / 2f);
        u2("ctr", width * v[1], height * (1f - v[2]));
        u1("cloudAmt", CLOUDS);
        u1("bump", RELIEF);
        u1("cloudLive", cloudsAreLive ? 1f : 0f);
        u3("E", -Math.sin(lo), Math.cos(lo), 0);
        u3("N", -Math.sin(la) * Math.cos(lo), -Math.sin(la) * Math.sin(lo), Math.cos(la));
        u3("F", Math.cos(la) * Math.cos(lo), Math.cos(la) * Math.sin(lo), Math.sin(la));
        u3("S", Math.cos(sun[0]) * Math.cos(sun[1]), Math.cos(sun[0]) * Math.sin(sun[1]), Math.sin(sun[0]));

        int p = GLES20.glGetAttribLocation(program, "p");
        GLES20.glEnableVertexAttribArray(p);
        GLES20.glVertexAttribPointer(p, 2, GLES20.GL_FLOAT, false, 0, quad);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }

    /** Subsolar point (lat, lon in radians), NOAA approximation. */
    static double[] subsolar(long millis) {
        double n = millis / 86400000.0 + 2440587.5 - 2451545.0;
        double L = (280.460 + 0.9856474 * n) % 360;
        double g = Math.toRadians((357.528 + 0.9856003 * n) % 360);
        double lam = Math.toRadians(L + 1.915 * Math.sin(g) + 0.020 * Math.sin(2 * g));
        double eps = Math.toRadians(23.439 - 0.0000004 * n);
        double dec = Math.asin(Math.sin(eps) * Math.sin(lam));
        double ra = Math.atan2(Math.cos(eps) * Math.sin(lam), Math.cos(lam));
        double gmst = (18.697374558 + 24.06570982441908 * n) % 24;
        double sunLon = Math.toDegrees(ra) - gmst * 15;
        sunLon = ((sunLon % 360) + 540) % 360 - 180;
        return new double[]{dec, Math.toRadians(sunLon)};
    }

    private void u1(String n, float a) { GLES20.glUniform1f(GLES20.glGetUniformLocation(program, n), a); }
    private void u2(String n, float a, float b) { GLES20.glUniform2f(GLES20.glGetUniformLocation(program, n), a, b); }
    private void u3(String n, double a, double b, double c) {
        GLES20.glUniform3f(GLES20.glGetUniformLocation(program, n), (float) a, (float) b, (float) c);
    }
}
