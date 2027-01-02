#version 150

// Volumetric clouds: drifting cumulus, and a derecho's shelf cloud with its rain and dust.
// Everything is in blocks, relative to the camera.

uniform sampler2D Sampler0;   // noise
uniform sampler2D Sampler1;   // scene depth
uniform mat4 InvViewProj;
uniform vec3 CamPos;          // wrapped, so the numbers stay small
uniform vec3 SunDir;
uniform vec3 SkyColor;
uniform float Time;           // seconds
uniform float Daylight;
uniform float Overcast;
uniform float Storm;          // 0 = no shelf cloud
uniform float Front;          // blocks still to go; negative once past
uniform vec2 Upwind;
uniform float Ground;         // world height of the ground under the camera
uniform float Dust;           // dust wall under the shelf
uniform float AirDust;        // dust around the camera once it has hit
uniform float Flash;
uniform float AirBrown;       // 1 = sandy dust, 0 = grey spray

in vec2 uv;
out vec4 fragColor;

float noise(vec3 x) {
    vec3 p = floor(x);
    vec3 f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    vec2 at = p.xy + vec2(37.0, 239.0) * p.z + f.xy;
    vec2 rg = textureLod(Sampler0, (at + 0.5) / 256.0, 0.0).yx;
    return mix(rg.x, rg.y, f.z);
}

float fbm(vec3 p) {
    float v = noise(p) * 0.53;
    v += noise(p * 2.0 + 17.0) * 0.27;
    v += noise(p * 4.0 + 43.0) * 0.13;
    v += noise(p * 8.0 + 71.0) * 0.07;
    return v;
}

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453);
}

// ---------------------------------------------------------------- cumulus
const float BASE = 196.0;
const float THICK = 90.0;

float cumulus(vec3 rel, bool detail) {
    vec3 w = rel + CamPos;
    float hf = (w.y - BASE) / THICK;
    if (hf <= 0.0 || hf >= 1.0) return 0.0;
    vec2 xz = w.xz + vec2(Time * 1.6, Time * 0.4);
    float cover = noise(vec3(xz * 0.01, 3.5)) * 0.68 + noise(vec3(xz * 0.03, 9.5)) * 0.32;
    float limit = mix(0.54, 0.22, Overcast);
    float shape = smoothstep(limit, limit + 0.2, cover);
    if (shape <= 0.0) return 0.0;
    // flat bottoms, domed tops that rise highest in the thickest parts
    float dome = smoothstep(0.0, 0.07, hf) * (1.0 - smoothstep(0.2, 1.0, hf / max(shape, 0.35)));
    float d = shape * dome * 1.35;
    if (d <= 0.03) return 0.0;
    if (detail) {
        vec3 q = vec3(xz.x, w.y, xz.y) * 0.04;
        d += (fbm(q) - 0.5) * 1.7 + (noise(q * 5.0) - 0.5) * 0.35 - 0.22;
    } else {
        d -= 0.25;
    }
    return clamp(d, 0.0, 1.0) * 0.085;
}

// ---------------------------------------------------------------- shelf cloud
// returns density; kind: 0 cloud, 1 rain, 2 dust
float shelf(vec3 rel, out vec3 albedo, bool detail) {
    vec3 w = rel + CamPos;
    float across = dot(w.xz, vec2(-Upwind.y, Upwind.x));
    float a = dot(rel.xz, vec2(-Upwind.y, Upwind.x));
    float s = dot(rel.xz, Upwind) - Front - a * a * 0.00022;
    float h = w.y - Ground;
    albedo = vec3(0.5);
    float ends = 1.0 - smoothstep(650.0, 950.0, abs(a));
    if (ends <= 0.0 || h > 215.0 || s < -55.0 || s > 330.0) return 0.0;

    float warp = fbm(vec3(across * 0.02, h * 0.04 - Time * 0.10, (s + Time * 2.0) * 0.02)) - 0.5;
    float fine = detail ? fbm(vec3(across * 0.06, h * 0.07 - Time * 0.22, s * 0.06 + Time * 0.15)) - 0.5 : 0.0;
    float s2 = s + warp * 34.0 + fine * 13.0;
    float h2 = h + warp * 13.0 + fine * 9.0;

    // stacked shelves, each leaning further back than the one below
    float wander = noise(vec3(across * 0.012, h * 0.01, 2.0)) - 0.5;
    float swell = noise(vec3(across * 0.028, 7.0, Time * 0.03)) - 0.5;
    s2 += swell * 26.0;
    float tier = 0.5 - 0.5 * cos((h2 - 36.0 + wander * 34.0) * 0.21);
    float face = max(0.0, h2 - 74.0) * 0.95 + tier * 17.0;
    float bottom = mix(31.0, 52.0, smoothstep(6.0, 55.0, s2));
    float body = smoothstep(0.0, 5.0, s2 - face) * smoothstep(0.0, 6.0, h2 - bottom)
            * (1.0 - smoothstep(130.0, 195.0, h2 + swell * 60.0)) * (1.0 - smoothstep(210.0, 300.0, s2));
    if (body > 0.001) {
        float high = smoothstep(40.0, 150.0, h2);
        float inward = smoothstep(2.0, 30.0, s2 - face);
        vec3 lit = mix(vec3(0.27, 0.31, 0.34), vec3(0.55, 0.59, 0.63), high);
        lit *= 0.68 + 0.44 * smoothstep(0.15, 0.95, tier);
        vec3 under = vec3(0.075, 0.11, 0.108);
        albedo = mix(lit, under, max(inward * (1.0 - high * 0.6), 1.0 - smoothstep(38.0, 56.0, h2)));
        albedo *= 0.85 + (warp + fine) * 0.9;
        return body * ends * clamp(0.55 + (warp + fine) * 1.5, 0.15, 1.0) * 0.23;
    }

    float density = 0.0;
    // the rain shaft, from the cloud base right down into the ground
    if (h2 <= bottom + 4.0 && s2 > 40.0) {
        float streak = noise(vec3(across * 0.16, h * 0.012 + Time * 1.3, s * 0.16));
        float sheet = noise(vec3(across * 0.03, 5.0, s * 0.03 + Time * 0.2));
        density = smoothstep(40.0, 85.0, s2) * (1.0 - smoothstep(210.0, 300.0, s2))
                * (0.25 + streak * streak * 1.2) * (0.35 + sheet) * 0.034 * ends;
        albedo = vec3(0.23, 0.29, 0.34) * (0.8 + streak * 0.4);
    }
    // the billowing wall of dust and fog that runs ahead of the rain
    if (Dust > 0.0 && h < 40.0 && s2 < 120.0) {
        float roll = fbm(vec3(across * 0.04, h * 0.07 - Time * 0.45, (s + Time * 7.0) * 0.04));
        float puff = roll * 2.6 - 0.9 - max(0.0, h - 2.0) / 30.0;
        float d = clamp(puff, 0.0, 1.0) * smoothstep(-40.0, -6.0, s2 - (1.0 - h / 40.0) * -14.0)
                * (1.0 - smoothstep(55.0, 120.0, s2)) * Dust * ends * 0.17;
        if (d > 0.0) {
            vec3 sand = mix(vec3(0.52, 0.42, 0.28), vec3(0.55, 0.55, 0.53), smoothstep(6.0, 36.0, h));
            sand *= 0.65 + roll * 0.7;
            albedo = mix(albedo, sand, d / (d + density + 0.0001));
            density += d;
        }
    }
    return density;
}

// ---------------------------------------------------------------- marching
bool slab(float originY, float dirY, float low, float high, inout float t0, inout float t1) {
    if (abs(dirY) < 0.0001) return originY > low && originY < high;
    float a = (low - originY) / dirY;
    float b = (high - originY) / dirY;
    t0 = max(t0, min(a, b));
    t1 = min(t1, max(a, b));
    return t1 > t0;
}

void main() {
    vec4 far = InvViewProj * vec4(uv * 2.0 - 1.0, 1.0, 1.0);
    vec3 dir = normalize(far.xyz / far.w);
    float depth = texture(Sampler1, uv).r;
    float limit = 2600.0;
    if (depth < 1.0) {
        vec4 hit = InvViewProj * vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
        limit = length(hit.xyz / hit.w);
    }
    float jitter = hash(gl_FragCoord.xy);
    float sun = max(dot(dir, SunDir), 0.0);
    float day = 0.14 + 0.86 * Daylight;

    vec3 colour = vec3(0.0);
    float through = 1.0;

    if (Storm > 0.0) {
        float t0 = 0.0, t1 = min(limit, 1150.0);
        if (slab(CamPos.y, dir.y, Ground - 45.0, Ground + 215.0, t0, t1)) {
            float t = t0 + jitter * 2.5;
            for (int i = 0; i < 170 && t < t1 && through > 0.015; i++) {
                float stride = max(2.2, t * 0.016);
                vec3 p = dir * t;
                vec3 albedo;
                float d = shelf(p, albedo, t < 520.0) * Storm;
                if (d > 0.0005) {
                    vec3 other;
                    float above = shelf(p + vec3(Upwind.x * -7.0, 13.0, Upwind.y * -7.0), other, false);
                    float shade = 0.55 + 0.65 * exp(-above * 22.0);
                    vec3 lit = albedo * shade * day * 1.08;
                    lit += vec3(0.75, 0.8, 0.9) * Flash * smoothstep(60.0, 0.0,
                            abs(dot(p.xz, vec2(-Upwind.y, Upwind.x)) - sin(floor(Time * 0.4)) * 200.0));
                    // distance washes the far parts towards the sky
                    lit = mix(lit, SkyColor, smoothstep(280.0, 1150.0, t) * 0.75);
                    float alpha = 1.0 - exp(-d * stride);
                    colour += through * alpha * lit;
                    through *= 1.0 - alpha;
                    t += stride;
                } else {
                    t += stride * 1.7;
                }
            }
        }
    }

    // dust and fog tearing past on every side once the front has hit
    if (AirDust > 0.0) {
        float t = 2.0 + jitter * 3.0;
        vec2 blown = Upwind * Time * 38.0;
        for (int i = 0; i < 22 && t < min(limit, 110.0) && through > 0.02; i++) {
            float stride = 2.0 + t * 0.09;
            vec3 w = dir * t + CamPos;
            float low = 1.0 - smoothstep(6.0, 34.0, w.y - Ground);
            float n = fbm(vec3((w.x + blown.x) * 0.05, w.y * 0.12, (w.z + blown.y) * 0.05));
            float d = AirDust * (0.25 + 0.75 * low) * smoothstep(0.38, 0.75, n) * 0.06;
            float alpha = 1.0 - exp(-d * stride);
            vec3 tint = mix(vec3(0.5, 0.54, 0.57), vec3(0.55, 0.48, 0.35), AirBrown);
            colour += through * alpha * tint * (0.6 + n * 0.7) * day;
            through *= 1.0 - alpha;
            t += stride;
        }
    }

    // fair-weather and overcast cumulus, behind whatever is nearer
    float c0 = 0.0, c1 = min(limit, 2400.0);
    if (through > 0.02 && slab(CamPos.y, dir.y, BASE, BASE + THICK, c0, c1)) {
        c1 = min(c1, c0 + 520.0);
        float stride = max((c1 - c0) / 44.0, 3.0);
        float t = c0 + jitter * stride;
        for (int i = 0; i < 46 && t < c1 && through > 0.02; i++) {
            vec3 p = dir * t;
            float d = cumulus(p, true);
            if (d > 0.0005) {
                float toSun = cumulus(p + SunDir * 14.0, false) + cumulus(p + SunDir * 34.0, false);
                float lightness = exp(-toSun * 14.0);
                float hf = clamp((p.y + CamPos.y - BASE) / THICK, 0.0, 1.0);
                vec3 ambient = mix(vec3(0.50, 0.57, 0.68), vec3(0.80, 0.85, 0.93), hf);
                vec3 lit = ambient * 0.78 + vec3(1.0, 0.95, 0.86) * lightness * (0.34 + 0.3 * pow(sun, 6.0));
                lit *= day * (1.0 - Overcast * 0.58) * (1.0 - Storm * 0.45);
                float haze = smoothstep(500.0, 2300.0, t);
                float alpha = (1.0 - exp(-d * stride)) * (1.0 - haze);
                colour += through * alpha * mix(lit, SkyColor, haze * 0.8);
                through *= 1.0 - alpha;
            }
            t += stride;
        }
    }

    fragColor = vec4(colour, 1.0 - through);
}
