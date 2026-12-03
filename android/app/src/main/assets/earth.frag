// Live Earth fragment shader (shared by the Android app and the web version).
// The globe is drawn per pixel: day map, city lights, terrain relief, ocean glint, and a cloud
// layer on its own shell slightly above the surface (parallax, overhang at the limb, shadows).
// Each platform prepends a small prelude defining IN (varying), TEX (texture lookup) and FRAG
// (output colour): GLSL ES 3.00 on Android, WebGL 1 + OES_standard_derivatives on the web.
IN vec2 uv;
uniform sampler2D dayT, lightsT, glowT, cloudT, heightT, landT;
uniform float bump, cloudAmt, cloudLive;   // cloudLive: 1 = satellite map (opacity in .r, top height in .a)
uniform vec2 res; uniform float rad; uniform vec2 ctr;
uniform vec3 E, N, F, S;                   // view basis (east, north, toward viewer) and sun direction

const float PI = 3.14159265;
const float SHELL = 1.007;      // cloud layer radius; real cloud tops are ~0.002, exaggerated so it reads
const float SHADOW_H = 0.006;   // shadow casting height
const float PUFF = 1.4;         // cloud volume (lit/shaded sides) strength

vec2 toUV(vec3 w) {
  float la = asin(clamp(w.z, -1., 1.)), lo = atan(w.y, w.x);
  return vec2((lo + PI) / (2. * PI), (PI * .5 - la) / PI);
}
void tangents(vec3 w, out vec3 eE, out vec3 eN) {
  eE = normalize(vec3(-w.y, w.x, 0.) + vec3(1e-5, 0., 0.));
  eN = cross(w, eE);
}
float polar(vec3 w) { return smoothstep(.97, .82, abs(w.z)); }   // hide polar texture seams
float dens(vec2 t) {
  float c = TEX(cloudT, t).r;
  return (cloudLive > .5 ? c : smoothstep(.12, .85, c)) * cloudAmt;
}
// Cloud-top height 0..1. Satellite: from infrared coldness. Static map: thicker = taller.
float topH(vec2 t, float d) { return cloudLive > .5 ? TEX(cloudT, t).a : smoothstep(.15, 1., d / max(cloudAmt, .01)); }

void main() {
  vec2 px = (uv * .5 + .5) * res;
  vec2 d = (px - ctr) / rad;
  float r = length(d);
  float aa = 1.5 / rad;
  vec3 col = vec3(0.);

  // Surface point and day colour, fetched here in uniform control flow because the day map is
  // mipmapped (8K). Longitude wraps at +-180 deg; picking whichever of two parametrisations has
  // the smaller screen-space derivative keeps mipmap selection correct across that seam.
  float rr = min(r, 1.);
  float z = sqrt(max(0., 1. - rr * rr));
  vec3 w = normalize(d.x * E + d.y * N + z * F);
  vec2 t = toUV(w);
  float ua = t.x, ub = fract(ua + .5) - .5;
  float uday = fwidth(ua) <= fwidth(ub) + 1e-6 ? ua : ub;
  vec3 day = TEX(dayT, vec2(uday, t.y)).rgb;

  // ---------- clouds, sampled where the view ray meets the cloud shell ----------
  float c = 0.;
  vec3 cc = vec3(0.);
  if (r < SHELL) {
    float zc = sqrt(max(0., SHELL * SHELL - r * r));
    vec3 wc = normalize(d.x * E + d.y * N + zc * F);
    vec2 tc = toUV(wc);
    c = dens(tc) * polar(wc);
    if (c > .003) {
      float h = topH(tc, c);
      vec3 cE, cN; tangents(wc, cE, cN);
      vec2 du = vec2(2. / 2048., 0.), dv = vec2(0., 2. / 1024.);
      float gE = dens(tc + du) - dens(tc - du), gN = dens(tc - dv) - dens(tc + dv);
      float cosLat = max(sqrt(1. - wc.z * wc.z), .08);
      vec3 nc = normalize(wc - PUFF * (1. + h) * (gE / cosLat * cE + gN * cN));   // puffy volume
      float lc = dot(wc, S) + h * .05;               // high tops keep the sun after the ground is dark
      float cDay = smoothstep(-.08, .12, lc);
      float diff = max(dot(nc, S) + h * .05, 0.);
      vec3 cloudLit = vec3(1., .99, .97) * (.06 + pow(diff, .6)) * (.82 + .18 * h) * (1. - .12 * c * c);
      vec3 cloudNight = vec3(.075, .09, .135);       // faint, moonlit
      cc = mix(cloudNight, cloudLit, cDay) + vec3(1., .5, .22) * exp(-pow(lc / .05, 2.)) * .14 * (.4 + h);
      float zv = zc / SHELL;
      c = 1. - pow(1. - min(c, .995), mix(1., 2.2, 1. - zv));   // seen edge-on near the limb: thicker
      c *= smoothstep(SHELL, SHELL - 2. * aa, r);
    } else {
      c = 0.;
    }
  }

  // ---------- surface ----------
  float surfMask = smoothstep(1. + aa, 1. - aa, r);
  if (r < 1. + aa) {
    float city = TEX(lightsT, t).r;
    float glow = TEX(glowT, t).r;
    float l = dot(w, S);                              // sine of the sun's elevation here

    // terrain relief: tilt the normal by the elevation gradient (strongest at low sun)
    vec3 eE, eN; tangents(w, eE, eN);
    vec2 du = vec2(1.5 / 4096., 0.), dv = vec2(0., 1.5 / 2048.);
    float hE = TEX(heightT, t + du).r, hW = TEX(heightT, t - du).r;
    float hN = TEX(heightT, t - dv).r, hS = TEX(heightT, t + dv).r;
    float cosLat = max(sqrt(1. - w.z * w.z), .08);
    vec3 nrm = normalize(w - bump * ((hE - hW) / cosLat * eE + (hN - hS) * eN));
    float ln = dot(nrm, S);

    // cloud shadow: the cloud between this point and the sun
    vec3 ws = normalize(w + (S - l * w) * (SHADOW_H / max(l, .1)));
    float sh = dens(toUV(ws)) * polar(ws) * smoothstep(-.02, .1, l);

    // sun glint on open water
    float land = TEX(landT, t).r;
    float sp = max(dot(w, normalize(S + F)), 0.);
    vec3 glint = vec3(1., .92, .78) * (pow(sp, 160.) * .55 + pow(sp, 18.) * .04) * (1. - land) * smoothstep(0., .12, l);

    float dayAmt = smoothstep(-.06, .14, l);
    vec3 lit = day * (.06 + 1.05 * pow(max(ln, 0.), .75)) * (1. - .6 * sh) + glint * (1. - sh);
    vec3 twi = vec3(1., .5, .2) * exp(-pow((l + .01) / .045, 2.)) * .045;
    vec3 nightBase = day * vec3(.03, .045, .12) + vec3(.003, .005, .018);

    // city lights switch on one by one after sunset
    float rnd = fract(sin(dot(floor(t * vec2(683., 341.)), vec2(12.9898, 78.233))) * 43758.55);
    float dark = smoothstep(.02, -.21, l);
    float on = smoothstep(rnd * .7, rnd * .7 + .3, dark);
    vec3 lights = vec3(1., .80, .48) * pow(city, 1.15) * 2.6 * on + vec3(1., .60, .26) * glow * glow * .75 * dark;
    lights *= .45 + .55 * smoothstep(0., .35, z);

    vec3 surface = mix(nightBase, lit, dayAmt) + twi * (1. - dayAmt * .6);
    vec3 s = mix(surface, cc, c)
           + lights * (1. - dayAmt) * (1. - c * .8)
           + vec3(1., .55, .25) * glow * c * .35 * dark;          // city light glowing through cloud
    float rim = pow(1. - z, 2.5);
    s += vec3(.35, .6, 1.) * rim * smoothstep(-.25, .35, l) * .9;
    s += vec3(.08, .12, .3) * rim * .25;
    col = s * surfMask;
  }
  // clouds overhanging the limb, against space
  col += cc * c * (1. - surfMask);

  // atmosphere halo
  if (r > 1. - aa) {
    vec3 wh = normalize(d.x * E + d.y * N);
    float h = exp(-(r - 1.) * 28.) * smoothstep(-.35, .4, dot(wh, S));
    col += vec3(.3, .55, 1.) * h * .55 * smoothstep(1. - aa, 1. + aa, r);
  }
  FRAG = vec4(col, 1.);
}
