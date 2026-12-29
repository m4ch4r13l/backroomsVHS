package com.backrooms.vhs.render

import android.opengl.GLES30
import android.util.Log

object Shaders {

    const val SCENE_VERTEX = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aUv;
layout(location = 3) in float aAo;

uniform mat4 uViewProj;
uniform mat4 uModel;
uniform highp float uTime;
uniform highp int uIsGlitch;

out vec3 vWorldPos;
out vec3 vNormal;
out vec2 vUv;
out float vAo;

void main() {
    vec4 worldPos = uModel * vec4(aPos, 1.0);
    if (uIsGlitch == 1) {
        worldPos.x += sin(worldPos.y * 5.0 + uTime * 3.5) * 0.004;
    }
    vWorldPos = worldPos.xyz;
    vNormal = mat3(uModel) * aNormal;
    vUv = aUv;
    vAo = aAo;
    gl_Position = uViewProj * worldPos;
}
"""

    const val SCENE_FRAGMENT = """#version 300 es
precision highp float;

const int MAX_LIGHTS = 16;

in vec3 vWorldPos;
in vec3 vNormal;
in vec2 vUv;
in float vAo;

uniform sampler2D uTex;
uniform vec3 uCamPos;
uniform vec3 uFlashDir;
uniform float uFlashOn;
uniform float uFlashBattery;
uniform vec3 uFogColor;
uniform float uFogDensity;
uniform vec3 uAmbientColor;
uniform highp float uTime;
uniform int uIsEmissive;
uniform highp int uIsGlitch;
uniform int uLightCount;
uniform vec4 uLightPosRadius[MAX_LIGHTS];
uniform vec4 uLightColorIntensity[MAX_LIGHTS];

out vec4 fragColor;

vec3 safeNormalize(vec3 v, vec3 fallbackDir) {
    float lenSq = dot(v, v);
    if (lenSq <= 0.000001) {
        return fallbackDir;
    }
    return v / max(sqrt(max(lenSq, 0.0001)), 0.0001);
}

void main() {
    vec2 uv = vUv;
    vec3 texColor = max(texture(uTex, uv).rgb, vec3(0.0));
    vec3 toFrag = vWorldPos - uCamPos;
    float viewDistSq = max(dot(toFrag, toFrag), 0.0);
    float viewDist = sqrt(max(viewDistSq, 0.0001));
    vec3 viewDir = toFrag / max(viewDist, 0.0001);
    float safeAo = clamp(vAo, 0.0, 1.0);

    vec3 color;
    if (uIsEmissive == 1) {
        color = texColor * 1.38;
    } else if (uIsGlitch == 1) {
        // Subtle dark damp anomaly wall with faint red fissure flicker (no rainbow glitch)
        float flicker = 0.72 + 0.28 * sin(uTime * 5.2 + sin(uTime * 13.7));
        float crackGlow = smoothstep(0.08, 0.0, texColor.g - texColor.r * 0.25);
        color = texColor * 0.78 + vec3(0.40, 0.05, 0.04) * (crackGlow * flicker * 0.55);
    } else {
        vec3 n = safeNormalize(vNormal, vec3(0.0, 1.0, 0.0));

        // Very low global ambient so DARK zones & lamp-less areas stay genuinely dark
        vec3 totalLight = max(uAmbientColor, vec3(0.0)) * safeAo;

        // Broad fluorescent Point Lights with indirect bounce wrap (adds zero light where no lamps exist)
        for (int i = 0; i < MAX_LIGHTS; i++) {
            if (i >= uLightCount) break;
            vec4 pr = uLightPosRadius[i];
            vec4 ci = uLightColorIntensity[i];
            float intensity = max(ci.w, 0.0);
            float radius = max(pr.w, 0.001);
            if (intensity <= 0.01) continue;

            vec3 lVec = pr.xyz - vWorldPos;
            float dSq = max(dot(lVec, lVec), 0.0);
            if (dSq > radius * radius) continue;

            float d = sqrt(max(dSq, 0.0001));
            vec3 lDir = lVec / max(d, 0.0001);
            float nDotL = max(dot(n, lDir), 0.0);
            float bounceWrap = nDotL * 0.72 + 0.28;
            float atten = 1.0 / max(1.0 + 0.08 * d + 0.024 * d * d, 0.0001);
            float nd = clamp(d / radius, 0.0, 1.0);
            float smoothCutoff = clamp(1.0 - nd * nd, 0.0, 1.0);
            smoothCutoff *= smoothCutoff;
            totalLight += max(ci.rgb, vec3(0.0)) * (intensity * bounceWrap * atten * smoothCutoff * mix(0.72, 1.0, safeAo));
        }

        // First-person flashlight Spot Light cone for DARK zones & unlit corners
        if (uFlashOn > 0.5 && uFlashBattery > 0.01) {
            vec3 flashDir = safeNormalize(uFlashDir, vec3(0.0, 0.0, -1.0));
            float spotCos = dot(viewDir, flashDir);
            float cone = smoothstep(0.74, 0.94, spotCos);
            float atten = 1.0 / max(1.0 + viewDist * 0.12 + viewDist * viewDist * 0.042, 0.0001);
            float nDotL = max(dot(n, -viewDir), 0.20);
            float batFactor = mix(0.32, 1.0, clamp(uFlashBattery / 25.0, 0.0, 1.0));
            totalLight += vec3(0.98, 0.96, 0.90) * (cone * atten * nDotL * 2.05 * batFactor);
        }

        color = texColor * totalLight;
        // Soft highlight compression so overlapping fluorescent lamps stay rich and textured
        vec3 denom = max(vec3(1.0) + max(color - vec3(0.84), vec3(0.0)) * 0.58, vec3(0.0001));
        color = color / denom;
    }

    // Smooth atmospheric fog fading distant corridors naturally
    float fogArg = clamp(viewDist * max(uFogDensity, 0.0), 0.0001, 16.0);
    float fogExp = clamp(pow(fogArg, 1.55), 0.0, 16.0);
    float fogAmount = clamp(1.0 - exp(-fogExp), 0.0, 1.0);
    color = mix(color, clamp(uFogColor, 0.0, 1.0), fogAmount);

    fragColor = vec4(clamp(color, 0.0, 4.0), 1.0);
}
"""

    const val FLARE_VERTEX = """#version 300 es
layout(location = 0) in vec2 aCorner;
layout(location = 1) in vec2 aUv;

uniform mat4 uViewProj;
uniform vec3 uCamRight;
uniform vec3 uCamUp;
uniform vec3 uFlarePos;
uniform float uFlareSize;

out vec2 vUv;

void main() {
    vec3 worldPos = uFlarePos
        + uCamRight * (aCorner.x * uFlareSize)
        + uCamUp * (aCorner.y * uFlareSize);
    vUv = aUv;
    gl_Position = uViewProj * vec4(worldPos, 1.0);
}
"""

    const val FLARE_FRAGMENT = """#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uFlareTex;
uniform vec4 uFlareColorAlpha;
out vec4 fragColor;
void main() {
    vec4 t = texture(uFlareTex, clamp(vUv, 0.0, 1.0));
    vec3 rgb = clamp(uFlareColorAlpha.rgb * t.rgb, 0.0, 1.0);
    float a = clamp(t.a * uFlareColorAlpha.a, 0.0, 1.0);
    fragColor = vec4(rgb, a);
}
"""

    const val LINE_VERTEX = """#version 300 es
layout(location = 0) in vec3 aPos;
uniform mat4 uViewProj;
void main() {
    gl_Position = uViewProj * vec4(aPos, 1.0);
}
"""

    const val LINE_FRAGMENT = """#version 300 es
precision highp float;
uniform vec4 uColor;
out vec4 fragColor;
void main() {
    fragColor = clamp(uColor, 0.0, 1.0);
}
"""

    const val VHS_VERTEX = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUv;
out vec2 vUv;
void main() {
    vUv = aUv;
    gl_Position = vec4(aPos, 0.0, 1.0);
}
"""

    const val VHS_FRAGMENT = """#version 300 es
precision highp float;

in vec2 vUv;
uniform sampler2D uSceneTex;
uniform highp float uTime;
uniform float uDistortion;      // 0..1 driven by ANOMALY zone / entity dread (0 in calm zones)
uniform float uGrain;           // ~0.02 calm, ~0.05 liminal, up to ~0.18 danger
uniform float uScanline;        // ~0.04 calm, ~0.07 liminal, up to ~0.16 danger
uniform float uChroma;          // ~0.0004 calm, ~0.0012 liminal, capped at 0.0046 danger
uniform float uVignette;        // ~0.14 calm, ~0.24 liminal, up to ~0.46 danger
uniform float uDamageFlash;
uniform float uTransitionNoise;
uniform vec2 uTexelSize;

out vec4 fragColor;

float rand(vec2 co) {
    vec2 wrapped = mod(co, 1024.0);
    return fract(sin(dot(wrapped, vec2(12.9898, 78.233))) * 43758.5453);
}

void main() {
    vec2 baseUv = clamp(vUv, 0.001, 0.999);
    vec2 cc = baseUv - 0.5;
    float distSq = max(dot(cc, cc), 0.0);
    float distLen = sqrt(max(distSq, 0.0001));
    float safeDistortion = clamp(uDistortion, 0.0, 1.0);
    vec2 uv = 0.5 + cc * (1.0 + distSq * (0.032 + safeDistortion * 0.036));
    uv = clamp(uv, 0.001, 0.999);

    // Tracking band & horizontal VHS slices strictly gated by uDistortion (zero in calm rooms)
    float band = 0.0;
    if (safeDistortion > 0.015) {
        band = smoothstep(0.90, 0.99, sin(uv.y * 8.0 - uTime * 2.1));
        float jitter = (rand(vec2(floor(uv.y * 92.0), floor(uTime * 18.0))) - 0.5);
        float sliceCut = step(0.965 - safeDistortion * 0.05, rand(vec2(floor(uv.y * 28.0), floor(uTime * 14.0))));
        float horizOffset = jitter * (safeDistortion * 0.014)
                          + band * (safeDistortion * 0.012)
                          + sliceCut * jitter * (safeDistortion * 0.022);
        uv.x = clamp(uv.x + horizOffset, 0.001, 0.999);
    }

    // Radial chromatic aberration capped so doors & furniture remain readable even in chases
    float chroma = clamp(uChroma * (0.55 + distSq * 2.2), 0.0, 0.0046);
    vec2 dir = cc / max(distLen, 0.0001);
    vec3 color;
    if (chroma > 0.00005) {
        vec2 uvR = clamp(uv + dir * chroma, 0.001, 0.999);
        vec2 uvB = clamp(uv - dir * chroma, 0.001, 0.999);
        color = vec3(
            texture(uSceneTex, uvR).r,
            texture(uSceneTex, uv).g,
            texture(uSceneTex, uvB).b
        );
    } else {
        color = texture(uSceneTex, uv).rgb;
    }
    color = max(color, vec3(0.0));

    // Gentle 4-tap bloom halo around bright fluorescent lights
    vec2 px = max(uTexelSize, vec2(1.0 / 480.0, 1.0 / 270.0));
    vec3 s0 = max(texture(uSceneTex, clamp(uv + vec2(px.x, 0.0), 0.001, 0.999)).rgb - vec3(0.72), vec3(0.0));
    vec3 s1 = max(texture(uSceneTex, clamp(uv - vec2(px.x, 0.0), 0.001, 0.999)).rgb - vec3(0.72), vec3(0.0));
    vec3 s2 = max(texture(uSceneTex, clamp(uv + vec2(0.0, px.y), 0.001, 0.999)).rgb - vec3(0.72), vec3(0.0));
    vec3 s3 = max(texture(uSceneTex, clamp(uv - vec2(0.0, px.y), 0.001, 0.999)).rgb - vec3(0.72), vec3(0.0));
    color += (s0 + s1 + s2 + s3) * 0.14;

    // Subtle dynamic scanlines
    float scanWave = 0.5 + 0.5 * sin(baseUv.y * 270.0 * 3.14159);
    color *= (1.0 - clamp(uScanline, 0.0, 0.25) * scanWave);

    // Subtle analog grain
    float grain = (rand(baseUv * 420.0 + uTime * 13.7) - 0.5);
    color += vec3(grain * clamp(uGrain, 0.0, 0.24));

    // Tracking static tear only when danger/anomaly distortion is noticeable
    if (band > 0.3 && safeDistortion > 0.18) {
        color = mix(color, vec3(abs(grain) * 0.85), clamp((band - 0.3) * safeDistortion * 0.48, 0.0, 1.0));
    }

    // Soft dynamic vignette
    float vig = smoothstep(0.95, 0.22, distLen);
    color *= mix(1.0 - clamp(uVignette, 0.0, 0.60), 1.0, vig);

    // Safe gamma pow: avoid pow(0.0, x) which yields NaN on ARM Mali / MediaTek drivers
    color = pow(max(clamp(color, 0.0, 1.0), vec3(0.0001)), vec3(0.98, 0.99, 1.01));

    float safeDamage = clamp(uDamageFlash, 0.0, 1.0);
    if (safeDamage > 0.01) {
        color = mix(color, vec3(0.75, 0.06, 0.05), safeDamage * 0.55);
    }
    float safeNoise = clamp(uTransitionNoise, 0.0, 1.0);
    if (safeNoise > 0.01) {
        float snow = rand(baseUv * 240.0 + uTime * 61.3);
        color = mix(color, vec3(snow * 0.82), safeNoise);
    }

    vec3 finalColor = clamp(color, 0.0, 1.0);
    fragColor = vec4(finalColor, 1.0);
}
"""

    fun compileProgram(vertSrc: String, fragSrc: String): Int {
        val vert = compileShader(GLES30.GL_VERTEX_SHADER, vertSrc)
        val frag = compileShader(GLES30.GL_FRAGMENT_SHADER, fragSrc)
        if (vert == 0 || frag == 0) {
            if (vert != 0) GLES30.glDeleteShader(vert)
            if (frag != 0) GLES30.glDeleteShader(frag)
            return 0
        }
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vert)
        GLES30.glAttachShader(prog, frag)
        GLES30.glLinkProgram(prog)
        val status = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, status, 0)
        GLES30.glDeleteShader(vert)
        GLES30.glDeleteShader(frag)
        if (status[0] == 0) {
            Log.e("BackroomsShaders", "Link error: ${GLES30.glGetProgramInfoLog(prog)}")
            GLES30.glDeleteProgram(prog)
            return 0
        }
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, src)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e("BackroomsShaders", "Compile error ($type): ${GLES30.glGetShaderInfoLog(shader)}")
            GLES30.glDeleteShader(shader)
            return 0
        }
        return shader
    }
}
