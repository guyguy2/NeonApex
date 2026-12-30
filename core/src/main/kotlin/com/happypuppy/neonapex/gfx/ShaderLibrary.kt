package com.happypuppy.neonapex.gfx

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.badlogic.gdx.utils.Disposable

/**
 * Compiles all GLES 3.0 (#version 300 es) shaders backing the 6 rendering principles:
 * 1. Procedural Instancing (pbrInstanced + occluderInstanced)
 * 2. PBR Textures (Cook-Torrance GGX + cotangent normal mapping + procedural sky/neon IBL)
 * 3. Planar Reflections (roadShader with exact reflected camera projection + Fresnel puddle blend)
 * 4. Emissive Bloom (brightPass + separable 9-tap Gaussian blur)
 * 5. Volumetric Light (volumetricCone + occlusion mask + 32-sample radial crepuscular god rays)
 * 6. Color Grading (ACES filmic tone mapping + 16x16x16 3D LUT strip + vignette/aberration)
 */
class ShaderLibrary : Disposable {
    val sky: ShaderProgram
    val pbrInstanced: ShaderProgram
    val pbrSingle: ShaderProgram
    val road: ShaderProgram
    val volumetricCone: ShaderProgram
    val occluderInstanced: ShaderProgram
    val occluderSingle: ShaderProgram
    val skyLightMask: ShaderProgram
    val volumetricRays: ShaderProgram
    val brightPass: ShaderProgram
    val blur: ShaderProgram
    val composite: ShaderProgram
    val particle: ShaderProgram
    val ghost: ShaderProgram

    init {
        val prevPedantic = ShaderProgram.pedantic
        val prevPreVert = ShaderProgram.prependVertexCode
        val prevPreFrag = ShaderProgram.prependFragmentCode
        ShaderProgram.pedantic = false
        ShaderProgram.prependVertexCode = ""
        ShaderProgram.prependFragmentCode = ""
        try {
            sky = compile("sky", FULLSCREEN_VERT, SKY_FRAG)
            pbrInstanced = compile("pbrInstanced", PBR_INSTANCED_VERT, PBR_FRAG)
            pbrSingle = compile("pbrSingle", PBR_SINGLE_VERT, PBR_FRAG)
            road = compile("road", ROAD_VERT, ROAD_FRAG)
            volumetricCone = compile("volumetricCone", VOL_CONE_VERT, VOL_CONE_FRAG)
            occluderInstanced = compile("occluderInstanced", PBR_INSTANCED_VERT, OCCLUDER_FRAG)
            occluderSingle = compile("occluderSingle", PBR_SINGLE_VERT, OCCLUDER_FRAG)
            skyLightMask = compile("skyLightMask", FULLSCREEN_VERT, SKY_LIGHT_MASK_FRAG)
            volumetricRays = compile("volumetricRays", FULLSCREEN_VERT, VOLUMETRIC_RAYS_FRAG)
            brightPass = compile("brightPass", FULLSCREEN_VERT, BRIGHT_PASS_FRAG)
            blur = compile("blur", FULLSCREEN_VERT, BLUR_FRAG)
            composite = compile("composite", FULLSCREEN_VERT, COMPOSITE_FRAG)
            particle = compile("particle", PARTICLE_VERT, PARTICLE_FRAG)
            ghost = compile("ghost", PBR_SINGLE_VERT, GHOST_FRAG)
        } finally {
            ShaderProgram.pedantic = prevPedantic
            ShaderProgram.prependVertexCode = prevPreVert
            ShaderProgram.prependFragmentCode = prevPreFrag
        }
    }

    private fun compile(name: String, vert: String, frag: String): ShaderProgram {
        val program = ShaderProgram(vert, frag)
        if (!program.isCompiled) {
            val log = program.log
            Gdx.app?.error("ShaderLibrary", "Failed compiling shader '$name':\n$log")
            throw IllegalStateException("Shader '$name' compile failed:\n$log")
        }
        return program
    }

    override fun dispose() {
        sky.dispose()
        pbrInstanced.dispose()
        pbrSingle.dispose()
        road.dispose()
        volumetricCone.dispose()
        occluderInstanced.dispose()
        occluderSingle.dispose()
        skyLightMask.dispose()
        volumetricRays.dispose()
        brightPass.dispose()
        blur.dispose()
        composite.dispose()
        particle.dispose()
        ghost.dispose()
    }

    companion object {
        private const val FULLSCREEN_VERT = """#version 300 es
in vec2 a_position;
in vec2 a_texCoord0;
out vec2 v_uv;
void main() {
    v_uv = a_texCoord0;
    gl_Position = vec4(a_position, 0.0, 1.0);
}
"""

        private const val SKY_FRAG = """#version 300 es
precision highp float;

in vec2 v_uv;
uniform mat4 u_invProjView;
uniform vec3 u_cameraPos;
uniform vec3 u_sunDir;
uniform float u_time;
uniform float u_isReflection;
uniform float u_dayFactor;

out vec4 fragColor;

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float valueNoise2(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float fbmClouds(vec2 p) {
    float sum = 0.0;
    float amp = 0.5;
    for (int i = 0; i < 4; i++) {
        sum += valueNoise2(p) * amp;
        p = p * 2.07 + vec2(13.1, 7.7);
        amp *= 0.5;
    }
    return sum;
}

void main() {
    vec2 ndc = v_uv * 2.0 - 1.0;
    vec4 worldFar = u_invProjView * vec4(ndc, 1.0, 1.0);
    vec3 dir = normalize(worldFar.xyz / worldFar.w - u_cameraPos);
    float y = clamp(dir.y, -0.3, 1.0);
    float h = clamp(max(y, 0.0), 0.0, 1.0);

    // Rich synthwave midnight sky gradient
    vec3 nZenith = vec3(0.014, 0.024, 0.072);
    vec3 nMidSky = vec3(0.048, 0.036, 0.145);
    vec3 nHorizon = vec3(0.24, 0.065, 0.24);
    vec3 cyanBand = vec3(0.035, 0.22, 0.34);

    vec3 nightCol = mix(nHorizon, nMidSky, pow(h, 0.42));
    nightCol = mix(nightCol, nZenith, smoothstep(0.18, 0.85, h));
    nightCol += cyanBand * exp(-abs(y - 0.04) * 16.0) * 0.55;

    // Bright sunlit clear daytime sky gradient
    vec3 dZenith = vec3(0.16, 0.48, 1.15);
    vec3 dMidSky = vec3(0.46, 0.82, 1.42);
    vec3 dHorizon = vec3(1.22, 1.38, 1.62);
    vec3 dayCol = mix(dHorizon, dMidSky, pow(h, 0.48));
    dayCol = mix(dayCol, dZenith, smoothstep(0.22, 0.90, h));

    vec3 sDir = normalize(u_sunDir);
    float cosAng = dot(dir, sDir);

    // Soft sunlit clouds in daytime
    if (u_dayFactor > 0.01 && y > 0.02) {
        vec2 cloudUv = dir.xz / (dir.y + 0.18) * 1.45 + vec2(u_time * 0.012, u_time * 0.004);
        float cVal = fbmClouds(cloudUv);
        float cloudMask = smoothstep(0.48, 0.78, cVal) * smoothstep(0.02, 0.20, y);
        float sunLit = 0.85 + 0.45 * pow(max(cosAng, 0.0), 3.0);
        vec3 cloudCol = mix(vec3(1.05, 1.15, 1.30), vec3(1.85, 1.78, 1.62), clamp(sunLit - 0.5, 0.0, 1.0));
        dayCol = mix(dayCol, cloudCol, cloudMask * 0.68);
    }

    // Night: distant horizon synthwave sun / moon orb with horizontal scan bars
    float nSunDisc = smoothstep(0.9925, 0.9955, cosAng);
    float nSunHalo = pow(max(cosAng, 0.0), 28.0) * 0.85 + pow(max(cosAng, 0.0), 6.0) * 0.16;
    float scanCut = smoothstep(0.0, 0.14, sin(dir.y * 190.0 - u_time * 0.8) + 0.35 + dir.y * 5.0);
    vec3 nSunColor = mix(vec3(1.0, 0.16, 0.58), vec3(1.0, 0.78, 0.32), clamp((dir.y - 0.02) * 8.0, 0.0, 1.0));
    nightCol += nSunColor * nSunDisc * scanCut * 4.2;
    nightCol += mix(vec3(1.0, 0.22, 0.60), vec3(0.12, 0.72, 1.0), 0.35) * nSunHalo;

    // Day: crisp bright solar disc with atmospheric Mie halo
    float dSunDisc = smoothstep(0.9968, 0.9984, cosAng);
    float dSunHalo = pow(max(cosAng, 0.0), 42.0) * 1.15 + pow(max(cosAng, 0.0), 6.0) * 0.28;
    dayCol += vec3(3.8, 3.4, 2.5) * dSunDisc;
    dayCol += vec3(1.45, 1.25, 0.95) * dSunHalo;

    // Subtle crisp starfield in upper sky (night only)
    if (y > 0.08 && u_isReflection < 0.5 && u_dayFactor < 0.99) {
        vec2 starUv = floor(dir.xz / (dir.y + 0.15) * 95.0);
        float star = hash21(starUv);
        if (star > 0.992) {
            float twinkle = 0.6 + 0.4 * sin(u_time * 3.0 + star * 60.0);
            nightCol += vec3(0.75, 0.90, 1.0) * twinkle * smoothstep(0.08, 0.35, y) * 1.1 * (1.0 - u_dayFactor);
        }
    }

    vec3 col = mix(nightCol, dayCol, u_dayFactor);

    // Subtle below-horizon blend (dark void at night, grounded urban concrete/asphalt in day)
    if (y < 0.0) {
        vec3 nBelow = mix(nHorizon * 0.45, vec3(0.01, 0.015, 0.03), clamp(-y * 5.0, 0.0, 1.0));
        vec3 dBelow = mix(vec3(0.32, 0.35, 0.40), vec3(0.20, 0.22, 0.26), clamp(-y * 4.5, 0.0, 1.0));
        col = mix(nBelow, dBelow, u_dayFactor);
    }

    fragColor = vec4(col, 1.0);
}
"""

        private const val PBR_INSTANCED_VERT = """#version 300 es
in vec3 a_position;
in vec3 a_normal;
in vec2 a_texCoord0;
in vec4 a_color;

// 12 floats per instance (GLES 3.0 hardware instancing)
in vec4 a_instPosScale;      // xyz = world pos, w = scaleX
in vec4 a_instRotScale;      // x = cosYaw, y = sinYaw, z = scaleY, w = scaleZ
in vec4 a_instTintEmissive;  // rgb = accent tint, a = emissive boost

uniform mat4 u_projView;

out vec3 v_worldPos;
out vec3 v_worldNormal;
out vec2 v_uv;
out vec4 v_color;
out vec4 v_tintEmissive;

void main() {
    vec3 sc = vec3(a_instPosScale.w, a_instRotScale.z, a_instRotScale.w);
    vec3 scaled = a_position * sc;
    float c = a_instRotScale.x;
    float s = a_instRotScale.y;
    vec3 rotPos = vec3(scaled.x * c - scaled.z * s, scaled.y, scaled.x * s + scaled.z * c);
    vec3 worldPos = rotPos + a_instPosScale.xyz;

    vec3 invSc = a_normal / max(sc, vec3(0.01));
    vec3 rotNorm = normalize(vec3(invSc.x * c - invSc.z * s, invSc.y, invSc.x * s + invSc.z * c));

    v_worldPos = worldPos;
    v_worldNormal = rotNorm;
    v_uv = a_texCoord0;
    v_color = a_color;
    v_tintEmissive = a_instTintEmissive;
    gl_Position = u_projView * vec4(worldPos, 1.0);
}
"""

        private const val PBR_SINGLE_VERT = """#version 300 es
in vec3 a_position;
in vec3 a_normal;
in vec2 a_texCoord0;
in vec4 a_color;

uniform mat4 u_projView;
uniform mat4 u_model;
uniform vec4 u_tintEmissive;

out vec3 v_worldPos;
out vec3 v_worldNormal;
out vec2 v_uv;
out vec4 v_color;
out vec4 v_tintEmissive;

void main() {
    vec4 wp = u_model * vec4(a_position, 1.0);
    v_worldPos = wp.xyz;
    v_worldNormal = normalize(mat3(u_model) * a_normal);
    v_uv = a_texCoord0;
    v_color = a_color;
    v_tintEmissive = u_tintEmissive;
    gl_Position = u_projView * wp;
}
"""

        private const val PBR_COMMON_FUNCTIONS = """
const float PI = 3.14159265359;

vec3 perturbNormal(vec3 N, vec3 pos, vec2 uv, vec3 mapN) {
    vec3 dp1 = dFdx(pos);
    vec3 dp2 = dFdy(pos);
    vec2 duv1 = dFdx(uv);
    vec2 duv2 = dFdy(uv);
    vec3 dp2perp = cross(dp2, N);
    vec3 dp1perp = cross(N, dp1);
    vec3 T = dp2perp * duv1.x + dp1perp * duv2.x;
    vec3 B = dp2perp * duv1.y + dp1perp * duv2.y;
    float invmax = inversesqrt(max(dot(T, T), dot(B, B)) + 1e-6);
    mat3 TBN = mat3(T * invmax, B * invmax, N);
    return normalize(TBN * (mapN * 2.0 - 1.0));
}

float distributionGGX(vec3 N, vec3 H, float roughness) {
    float a = roughness * roughness;
    float a2 = a * a;
    float NdotH = max(dot(N, H), 0.0);
    float denom = (NdotH * NdotH * (a2 - 1.0) + 1.0);
    return a2 / (PI * denom * denom + 1e-5);
}

float geometrySchlickGGX(float NdotV, float roughness) {
    float r = roughness + 1.0;
    float k = (r * r) * 0.125;
    return NdotV / (NdotV * (1.0 - k) + k + 1e-5);
}

float geometrySmith(vec3 N, vec3 V, vec3 L, float roughness) {
    return geometrySchlickGGX(max(dot(N, V), 0.0), roughness) *
           geometrySchlickGGX(max(dot(N, L), 0.0), roughness);
}

vec3 fresnelSchlick(float cosTheta, vec3 F0) {
    return F0 + (1.0 - F0) * pow(clamp(1.0 - cosTheta, 0.0, 1.0), 5.0);
}

vec3 evaluateLight(vec3 N, vec3 V, vec3 L, vec3 radiance, vec3 albedo, float roughness, float metallic, vec3 F0) {
    vec3 H = normalize(V + L);
    float NdotL = max(dot(N, L), 0.0);
    if (NdotL <= 0.0001) return vec3(0.0);
    float NdotV = max(dot(N, V), 0.001);

    float D = distributionGGX(N, H, roughness);
    float G = geometrySmith(N, V, L, roughness);
    vec3 F = fresnelSchlick(max(dot(H, V), 0.0), F0);

    vec3 spec = (D * G * F) / (4.0 * NdotV * NdotL + 0.001);
    vec3 kD = (vec3(1.0) - F) * (1.0 - metallic);
    return (kD * albedo / PI + spec) * radiance * NdotL;
}

vec3 sampleProceduralIBL(vec3 R, float roughness, float dayFactor) {
    float up = clamp(R.y, -1.0, 1.0);
    vec3 nSkyTop = vec3(0.05, 0.10, 0.24);
    vec3 nHorizonGlow = mix(vec3(0.08, 0.55, 0.78), vec3(0.75, 0.16, 0.52), 0.5 + 0.5 * sin(R.x * 2.5 + R.z));
    vec3 nGround = vec3(0.04, 0.03, 0.07);
    vec3 nEnv = up > 0.0 ? mix(nHorizonGlow, nSkyTop, pow(up, 0.55)) : mix(nHorizonGlow * 0.45, nGround, clamp(-up * 2.5, 0.0, 1.0));
    vec3 nightIbl = mix(nEnv, vec3(0.14, 0.15, 0.25), roughness * 0.65);

    vec3 dSkyTop = vec3(0.28, 0.62, 1.25);
    vec3 dHorizon = vec3(1.10, 1.24, 1.44);
    vec3 dGround = vec3(0.32, 0.33, 0.36);
    vec3 dEnv = up > 0.0 ? mix(dHorizon, dSkyTop, pow(up, 0.55)) : mix(dHorizon * 0.65, dGround, clamp(-up * 2.2, 0.0, 1.0));
    vec3 dayIbl = mix(dEnv, vec3(0.62, 0.68, 0.78), roughness * 0.55);

    return mix(nightIbl, dayIbl, dayFactor);
}
"""

        private const val PBR_FRAG = """#version 300 es
precision highp float;

in vec3 v_worldPos;
in vec3 v_worldNormal;
in vec2 v_uv;
in vec4 v_color;
in vec4 v_tintEmissive;

uniform sampler2D u_albedoMap;
uniform sampler2D u_normalMap;
uniform sampler2D u_armMap;
uniform sampler2D u_emissiveMap;

uniform vec3 u_cameraPos;
uniform vec3 u_sunDir;
uniform vec3 u_carPos;
uniform vec3 u_carForward;
uniform float u_clipY;
uniform float u_usePbr;
uniform float u_useBloom;
uniform float u_tintAlbedo;
uniform float u_emissiveGain;
uniform float u_dayFactor;
uniform float u_useCustomCarColors;
uniform vec3 u_carGlowColor;
uniform vec3 u_carRimColor;

out vec4 fragColor;
""" + PBR_COMMON_FUNCTIONS + """
void main() {
    if (v_worldPos.y < u_clipY) discard;

    vec3 baseN = normalize(v_worldNormal);
    vec3 V = normalize(u_cameraPos - v_worldPos);

    vec3 fogColor = mix(vec3(0.075, 0.042, 0.14), vec3(0.78, 0.92, 1.15), u_dayFactor);
    float fogRate = mix(0.0028, 0.0014, u_dayFactor);

    // Pure emissive geometry (headlights, taillights, neon gantry bars, rooftop crowns)
    if (v_color.a > 0.05) {
        vec3 baseEm = v_color.rgb;
        if (u_useCustomCarColors > 0.5) {
            // Remap player car underglow (2.1), rims (2.2), and taillight (2.9); keep headlights (3.0) crisp white-cyan
            if (v_color.a > 2.05 && v_color.a < 2.15) {
                baseEm = u_carGlowColor;
            } else if (v_color.a > 2.15 && v_color.a < 2.28) {
                baseEm = u_carRimColor;
            } else if (v_color.a > 2.82 && v_color.a < 2.95) {
                baseEm = mix(u_carGlowColor, vec3(1.0, 0.08, 0.24), 0.35);
            }
        }
        vec3 emColor = baseEm * mix(vec3(1.0), v_tintEmissive.rgb, step(0.95, dot(v_color.rgb, vec3(0.333))));
        float intensity = v_color.a * max(v_tintEmissive.a, 0.25) * u_emissiveGain * mix(1.0, 0.34, u_dayFactor);
        if (u_useBloom < 0.5) {
            intensity = min(intensity, 1.0);
        }
        float dist = length(v_worldPos - u_cameraPos);
        float fog = clamp(1.0 - exp(-dist * mix(0.0022, 0.0012, u_dayFactor)), 0.0, 0.85);
        vec3 emFogCol = mix(vec3(0.05, 0.03, 0.11), fogColor, u_dayFactor);
        fragColor = vec4(mix(emColor * intensity, emFogCol, fog * 0.6), 1.0);
        return;
    }

    vec3 rawTexAlbedo = texture(u_albedoMap, v_uv).rgb;
    vec3 texAlbedo = pow(rawTexAlbedo, vec3(2.2));
    // Lift architectural concrete/glass slightly in daylight so dark night-tuned textures stay legible
    if (u_tintAlbedo < 0.5 && u_dayFactor > 0.01) {
        vec3 dayLift = mix(texAlbedo, pow(max(rawTexAlbedo, vec3(0.001)), vec3(1.25)) * 1.15, 0.78);
        texAlbedo = mix(texAlbedo, dayLift, u_dayFactor);
    }
    vec3 albedo = texAlbedo * v_color.rgb * mix(vec3(1.0), v_tintEmissive.rgb, u_tintAlbedo);
    vec4 texEmi = texture(u_emissiveMap, v_uv);

    vec3 color;
    if (u_usePbr > 0.5) {
        vec3 arm = texture(u_armMap, v_uv).rgb;
        float ao = arm.r;
        float roughness = clamp(arm.g, 0.05, 0.96);
        float metallic = clamp(arm.b, 0.0, 1.0);
        vec3 N = perturbNormal(baseN, v_worldPos, v_uv, texture(u_normalMap, v_uv).rgb);
        vec3 F0 = mix(vec3(0.04), albedo, metallic);

        // Directional sun/moon light + opposing sky/neon fill light
        vec3 sunRadiance = mix(vec3(1.15, 0.72, 1.10), vec3(3.8, 3.5, 3.0), u_dayFactor);
        vec3 fillRadiance = mix(vec3(0.35, 0.85, 1.15), vec3(0.85, 1.25, 1.75), u_dayFactor);
        vec3 Lo = evaluateLight(N, V, normalize(u_sunDir), sunRadiance, albedo, roughness, metallic, F0);
        Lo += evaluateLight(N, V, normalize(vec3(-0.6, 0.7, 0.4)), fillRadiance, albedo, roughness, metallic, F0);

        // Dynamic player headlight spot (strong at night, subtle in daylight)
        float headlightScale = 1.0 - u_dayFactor * 0.85;
        vec3 toFrag = v_worldPos - (u_carPos + vec3(0.0, 0.6, 0.0));
        float dCar = length(toFrag);
        if (dCar < 55.0 && headlightScale > 0.05) {
            vec3 fragDir = toFrag / max(dCar, 0.01);
            float cone = smoothstep(0.62, 0.92, dot(fragDir, normalize(u_carForward)));
            float atten = cone / (1.0 + 0.015 * dCar * dCar);
            Lo += evaluateLight(N, V, -fragDir, vec3(5.5, 6.8, 7.8) * atten * headlightScale, albedo, roughness, metallic, F0);
        }
        vec3 LoDay = min(Lo, vec3(3.2));
        Lo = mix(Lo, LoDay, u_dayFactor);

        // Procedural Split-Sum IBL specular + ambient diffuse
        vec3 R = reflect(-V, N);
        vec3 F = fresnelSchlick(max(dot(N, V), 0.0), F0);
        vec3 envSpec = sampleProceduralIBL(R, roughness, u_dayFactor) * F * (1.0 - roughness * 0.55) * ao;
        vec3 ambientCol = mix(vec3(0.08, 0.09, 0.16), vec3(0.62, 0.74, 0.92), u_dayFactor);
        vec3 envDiff = ambientCol * albedo * (1.0 - metallic) * ao;
        color = envDiff + envSpec + Lo;
    } else {
        // Non-PBR flat Lambert fallback (for live Principle 2 comparison toggle)
        vec3 flatBase = v_color.rgb * mix(vec3(0.35), v_tintEmissive.rgb, u_tintAlbedo) * mix(0.65, 1.05, u_dayFactor);
        float ndl = max(dot(baseN, normalize(u_sunDir)), 0.0);
        float amb = mix(0.28, 0.55, u_dayFactor);
        color = flatBase * (amb + (1.0 - amb) * ndl) * mix(1.0, 1.5, u_dayFactor);
    }

    // Add procedural skyscraper window / surface emissive map (dimmed in daylight)
    float emiScale = (u_useBloom > 0.5) ? 1.55 : 0.75;
    emiScale *= mix(1.0, 0.06, u_dayFactor);
    color += texEmi.rgb * texEmi.a * emiScale;

    // Atmospheric haze
    float dist = length(v_worldPos - u_cameraPos);
    float fog = clamp(1.0 - exp(-dist * fogRate), 0.0, 0.92);
    color = mix(color, fogColor, fog);

    fragColor = vec4(color, 1.0);
}
"""

        private const val ROAD_VERT = """#version 300 es
in vec3 a_position;
in vec3 a_normal;
in vec2 a_texCoord0;
in vec4 a_color;

uniform mat4 u_projView;
uniform mat4 u_reflProjView;

out vec3 v_worldPos;
out vec3 v_worldNormal;
out vec2 v_uv;
out vec4 v_reflClip;

void main() {
    v_worldPos = a_position;
    v_worldNormal = a_normal;
    v_uv = a_texCoord0;
    v_reflClip = u_reflProjView * vec4(a_position, 1.0);
    gl_Position = u_projView * vec4(a_position, 1.0);
}
"""

        private const val ROAD_FRAG = """#version 300 es
precision highp float;

in vec3 v_worldPos;
in vec3 v_worldNormal;
in vec2 v_uv;
in vec4 v_reflClip;

uniform sampler2D u_albedoMap;
uniform sampler2D u_normalMap;
uniform sampler2D u_armMap;
uniform sampler2D u_emissiveMap;
uniform sampler2D u_reflectionMap;

uniform vec3 u_cameraPos;
uniform vec3 u_sunDir;
uniform vec3 u_carPos;
uniform vec3 u_carForward;
uniform float u_usePbr;
uniform float u_useReflections;
uniform float u_useBloom;
uniform float u_boostGlow;
uniform float u_dayFactor;
uniform vec3 u_underglowColor;

out vec4 fragColor;
""" + PBR_COMMON_FUNCTIONS + """
float roadHash(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

void main() {
    vec3 baseN = vec3(0.0, 1.0, 0.0);
    vec3 V = normalize(u_cameraPos - v_worldPos);

    vec3 rawAlbedo = texture(u_albedoMap, v_uv).rgb;
    vec3 texAlbedo = pow(rawAlbedo, vec3(2.2));
    // Sunlit tarmac reads as crisp medium charcoal instead of near-black tar
    if (u_dayFactor > 0.01) {
        vec3 dayRoad = pow(max(rawAlbedo, vec3(0.001)), vec3(1.12)) * 0.86;
        texAlbedo = mix(texAlbedo, dayRoad, u_dayFactor);
    }
    // Crisp high-frequency world-space mineral aggregate grit (fades gently with distance)
    float camDist = length(v_worldPos - u_cameraPos);
    float detailFade = clamp(1.0 - camDist * 0.014, 0.0, 1.0);
    if (u_usePbr > 0.5 && detailFade > 0.01) {
        float gritA = roadHash(floor(v_worldPos.xz * 14.0)) - 0.5;
        float gritB = roadHash(floor(v_worldPos.xz * 4.5 + 17.3)) - 0.5;
        float grit = (gritA * 0.6 + gritB * 0.4) * detailFade;
        texAlbedo *= (1.0 + grit * 0.34);
    }
    vec3 arm = texture(u_armMap, v_uv).rgb;
    vec4 texEmi = texture(u_emissiveMap, v_uv);

    float ao = arm.r;
    float roughness = clamp(arm.g, 0.14, 0.94);
    float metallic = clamp(arm.b, 0.0, 1.0);

    vec3 N = (u_usePbr > 0.5)
        ? perturbNormal(baseN, v_worldPos, v_uv, texture(u_normalMap, v_uv).rgb)
        : baseN;

    vec3 color;
    if (u_usePbr > 0.5) {
        vec3 F0 = mix(vec3(0.035), texAlbedo, metallic);
        vec3 sunRadiance = mix(vec3(1.15, 0.70, 1.15), vec3(3.6, 3.3, 2.9), u_dayFactor);
        vec3 Lo = evaluateLight(N, V, normalize(u_sunDir), sunRadiance, texAlbedo, roughness, metallic, F0);

        // Player car headlight beam pool + cyan underglow reflection on tarmac (dimmed in daylight)
        float nightScale = 1.0 - u_dayFactor * 0.85;
        vec3 toFrag = v_worldPos - u_carPos;
        float dCar = length(toFrag);
        if (dCar < 65.0 && nightScale > 0.05) {
            vec3 fDir = toFrag / max(dCar, 0.01);
            float spot = smoothstep(0.66, 0.94, dot(fDir, normalize(u_carForward)));
            float atten = spot / (1.0 + 0.0085 * dCar * dCar);
            vec3 Lhead = normalize((u_carPos + vec3(0.0, 0.9, 0.0)) - v_worldPos);
            Lo += evaluateLight(N, V, Lhead, vec3(8.0, 9.8, 11.5) * atten * nightScale, texAlbedo, roughness, metallic, F0);

            // Underglow pool right beneath the player car
            float under = exp(-dCar * dCar * 0.24);
            vec3 underCol = mix(u_underglowColor, vec3(1.0, 0.18, 0.65), u_boostGlow * 0.65);
            Lo += underCol * under * (0.48 + u_boostGlow * 0.55) * (1.1 - roughness * 0.5) * nightScale;
        }
        vec3 LoDay = min(Lo, vec3(3.2));
        Lo = mix(Lo, LoDay, u_dayFactor);

        vec3 envAmb = mix(vec3(0.075, 0.085, 0.14), vec3(0.58, 0.66, 0.78), u_dayFactor);
        vec3 envDiff = envAmb * texAlbedo * ao;
        color = envDiff + Lo;
    } else {
        float ndl = max(dot(baseN, normalize(u_sunDir)), 0.0);
        vec3 flatCol = mix(vec3(0.07, 0.08, 0.11), vec3(0.28, 0.30, 0.34), u_dayFactor);
        color = flatCol * (0.4 + 0.6 * ndl) * mix(1.0, 1.4, u_dayFactor);
        roughness = 0.65;
    }

    // Principle 3: Restrained Planar Reflections localized mostly to damp patches/puddles
    float NdotV = max(dot(N, V), 0.0);
    float wetness = smoothstep(0.68, 0.16, roughness);
    float baseFresnel = mix(0.04, 0.48, pow(1.0 - NdotV, 4.0)) * (0.14 + 0.86 * wetness);
    float fresnel = baseFresnel * mix(1.0, 0.42, u_dayFactor);
    float reflGain = mix(0.85, 0.65, u_dayFactor);
    if (u_useReflections > 0.5) {
        vec2 reflUv = (v_reflClip.xy / max(v_reflClip.w, 0.001)) * 0.5 + 0.5;
        // Normal-mapped ripple distortion: damp asphalt breaks up reflections organically
        vec2 distort = N.xz * (0.018 + roughness * 0.060);
        vec2 uvSample = clamp(reflUv + distort, vec2(0.002), vec2(0.998));

        // 5-tap roughness-adaptive blur for soft reflections on textured tarmac
        float spread = roughness * 0.0085;
        vec3 refl = texture(u_reflectionMap, uvSample).rgb * 0.40;
        refl += texture(u_reflectionMap, clamp(uvSample + vec2(spread, 0.0), vec2(0.002), vec2(0.998))).rgb * 0.15;
        refl += texture(u_reflectionMap, clamp(uvSample - vec2(spread, 0.0), vec2(0.002), vec2(0.998))).rgb * 0.15;
        refl += texture(u_reflectionMap, clamp(uvSample + vec2(0.0, spread), vec2(0.002), vec2(0.998))).rgb * 0.15;
        refl += texture(u_reflectionMap, clamp(uvSample - vec2(0.0, spread), vec2(0.002), vec2(0.998))).rgb * 0.15;

        color = mix(color, refl * reflGain, clamp(fresnel, 0.0, 0.52));
    } else {
        vec3 ibl = sampleProceduralIBL(reflect(-V, N), roughness, u_dayFactor);
        color = mix(color, ibl * reflGain, clamp(fresnel, 0.0, 0.52));
    }

    // Glowing neon road edge lines & lane markings (dialed down in daylight)
    float emiScale = (u_useBloom > 0.5) ? 2.6 : 0.9;
    emiScale *= mix(1.0, 0.18, u_dayFactor);
    color += texEmi.rgb * texEmi.a * emiScale;

    // Atmospheric distance fog
    float dist = length(v_worldPos - u_cameraPos);
    float fogRate = mix(0.0028, 0.0014, u_dayFactor);
    float fog = clamp(1.0 - exp(-dist * fogRate), 0.0, 0.92);
    vec3 fogColor = mix(vec3(0.075, 0.042, 0.14), vec3(0.78, 0.92, 1.15), u_dayFactor);
    color = mix(color, fogColor, fog);

    fragColor = vec4(color, 1.0);
}
"""

        private const val VOL_CONE_VERT = """#version 300 es
in vec3 a_position;
in vec3 a_normal;
in vec2 a_texCoord0;
in vec4 a_color;

uniform mat4 u_projView;
uniform mat4 u_model;

out vec3 v_worldPos;
out vec3 v_worldNormal;
out vec2 v_uv;

void main() {
    vec4 wp = u_model * vec4(a_position, 1.0);
    v_worldPos = wp.xyz;
    v_worldNormal = normalize(mat3(u_model) * a_normal);
    v_uv = a_texCoord0;
    gl_Position = u_projView * wp;
}
"""

        private const val VOL_CONE_FRAG = """#version 300 es
precision highp float;

in vec3 v_worldPos;
in vec3 v_worldNormal;
in vec2 v_uv;

uniform vec3 u_cameraPos;
uniform vec4 u_coneColor;
uniform float u_time;

out vec4 fragColor;

void main() {
    vec3 N = normalize(v_worldNormal);
    vec3 V = normalize(u_cameraPos - v_worldPos);

    // Soft radial edge attenuation so beam edges dissolve smoothly into night mist
    float edgeSoft = pow(abs(dot(N, V)), 1.9);
    // Axial attenuation from apex (v=0) to far end (v=1), plus soft near fade
    float axial = pow(clamp(1.0 - v_uv.y, 0.0, 1.0), 1.65) * smoothstep(0.0, 0.08, v_uv.y);
    // Subtle drifting mist density waves
    float mist = 0.80 + 0.20 * sin(v_worldPos.x * 0.45 + v_worldPos.z * 0.35 + u_time * 1.4);

    float alpha = edgeSoft * axial * mist * u_coneColor.a;
    fragColor = vec4(u_coneColor.rgb * alpha, alpha);
}
"""

        private const val OCCLUDER_FRAG = """#version 300 es
precision highp float;

in vec3 v_worldPos;
in vec3 v_worldNormal;
in vec2 v_uv;
in vec4 v_color;
in vec4 v_tintEmissive;

out vec4 fragColor;

void main() {
    // Emissive gantry bars emit colored light into the volumetric god-ray mask; solid buildings occlude black
    if (v_color.a > 2.5) {
        vec3 col = v_tintEmissive.rgb * 0.55;
        fragColor = vec4(col, 1.0);
    } else {
        fragColor = vec4(0.0, 0.0, 0.0, 1.0);
    }
}
"""

        private const val SKY_LIGHT_MASK_FRAG = """#version 300 es
precision highp float;

in vec2 v_uv;
uniform vec2 u_sunScreenPos;
uniform float u_sunVisible;
uniform float u_aspect;
uniform float u_dayFactor;

out vec4 fragColor;

void main() {
    vec2 d = v_uv - u_sunScreenPos;
    d.x *= u_aspect;
    float r = length(d);
    float core = exp(-r * r * 95.0) * 1.4;
    float glow = exp(-r * 6.5) * 0.55;
    vec3 nightSun = mix(vec3(1.0, 0.25, 0.62), vec3(1.0, 0.72, 0.35), clamp(core, 0.0, 1.0));
    vec3 daySun = mix(vec3(1.0, 0.88, 0.65), vec3(1.0, 0.98, 0.88), clamp(core, 0.0, 1.0));
    vec3 col = mix(nightSun, daySun, u_dayFactor);
    fragColor = vec4(col * (core + glow) * u_sunVisible, 1.0);
}
"""

        private const val VOLUMETRIC_RAYS_FRAG = """#version 300 es
precision highp float;

in vec2 v_uv;
uniform sampler2D u_occlusionMap;
uniform vec2 u_sunScreenPos;
uniform float u_sunVisible;
uniform int u_raySamples;

out vec4 fragColor;

float interleavedNoise(vec2 p) {
    vec3 magic = vec3(0.06711056, 0.00583715, 52.9829189);
    return fract(magic.z * fract(dot(p, magic.xy)));
}

void main() {
    if (u_sunVisible <= 0.001 || u_raySamples <= 0) {
        fragColor = vec4(0.0);
        return;
    }

    const int MAX_SAMPLES = 32;
    const float DENSITY = 0.88;
    const float DECAY = 0.945;
    float samplesF = float(clamp(u_raySamples, 4, MAX_SAMPLES));
    float weight = 0.058 * (32.0 / samplesF);

    vec2 deltaUv = (v_uv - u_sunScreenPos) * (DENSITY / samplesF);
    float jitter = interleavedNoise(gl_FragCoord.xy);
    vec2 uv = v_uv - deltaUv * jitter;

    float illuminationDecay = 1.0;
    vec3 accum = vec3(0.0);

    for (int i = 0; i < MAX_SAMPLES; i++) {
        if (i >= u_raySamples) break;
        uv -= deltaUv;
        vec2 clampedUv = clamp(uv, vec2(0.001), vec2(0.999));
        vec3 s = texture(u_occlusionMap, clampedUv).rgb;
        accum += s * illuminationDecay * weight;
        illuminationDecay *= DECAY;
    }

    fragColor = vec4(accum * u_sunVisible, 1.0);
}
"""

        private const val BRIGHT_PASS_FRAG = """#version 300 es
precision highp float;

in vec2 v_uv;
uniform sampler2D u_sceneTex;
uniform float u_threshold;
uniform float u_knee;

out vec4 fragColor;

void main() {
    vec3 c = texture(u_sceneTex, v_uv).rgb;
    float brightness = max(max(c.r, c.g), c.b);
    float soft = brightness - u_threshold + u_knee;
    soft = clamp(soft, 0.0, 2.0 * u_knee);
    soft = soft * soft / (4.0 * u_knee + 1e-5);
    float contrib = max(soft, brightness - u_threshold) / max(brightness, 1e-5);
    fragColor = vec4(c * max(contrib, 0.0), 1.0);
}
"""

        private const val BLUR_FRAG = """#version 300 es
precision highp float;

in vec2 v_uv;
uniform sampler2D u_tex;
uniform vec2 u_texelStep;

out vec4 fragColor;

void main() {
    vec3 result = texture(u_tex, v_uv).rgb * 0.227027027;
    result += texture(u_tex, v_uv + u_texelStep * 1.38461538).rgb * 0.316216216;
    result += texture(u_tex, v_uv - u_texelStep * 1.38461538).rgb * 0.316216216;
    result += texture(u_tex, v_uv + u_texelStep * 3.23076923).rgb * 0.070270270;
    result += texture(u_tex, v_uv - u_texelStep * 3.23076923).rgb * 0.070270270;
    fragColor = vec4(result, 1.0);
}
"""

        private const val COMPOSITE_FRAG = """#version 300 es
precision highp float;

in vec2 v_uv;
uniform sampler2D u_sceneTex;
uniform sampler2D u_bloomWideTex;
uniform sampler2D u_bloomTightTex;
uniform sampler2D u_volRaysTex;
uniform sampler2D u_lutTex;

uniform float u_useBloom;
uniform float u_useWideBloom;
uniform float u_useVolumetric;
uniform float u_useColorGrading;
uniform float u_useChromaticAberration;
uniform float u_boostAmount;
uniform float u_exposure;
uniform float u_dayFactor;

out vec4 fragColor;

vec3 acesFilm(vec3 x) {
    const float a = 2.51;
    const float b = 0.03;
    const float c = 2.43;
    const float d = 0.59;
    const float e = 0.14;
    return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
}

// Samples a 16x16x16 3D LUT packed as a 256x16 2D horizontal strip (x = b*16 + r, y = g)
vec3 sample3DLut(vec3 srgb, sampler2D lut) {
    const float DIM = 16.0;
    float bSlice = clamp(srgb.b, 0.0, 1.0) * (DIM - 1.0);
    float b0 = floor(bSlice);
    float b1 = min(b0 + 1.0, DIM - 1.0);
    float bFrac = bSlice - b0;

    float uOffset = (0.5 + clamp(srgb.r, 0.0, 1.0) * (DIM - 1.0)) / (DIM * DIM);
    float v = (0.5 + clamp(srgb.g, 0.0, 1.0) * (DIM - 1.0)) / DIM;

    vec3 c0 = texture(lut, vec2(b0 / DIM + uOffset, v)).rgb;
    vec3 c1 = texture(lut, vec2(b1 / DIM + uOffset, v)).rgb;
    return mix(c0, c1, bFrac);
}

void main() {
    vec2 centered = v_uv - 0.5;
    float ca = u_boostAmount * u_useChromaticAberration * 0.0055 * length(centered);
    vec3 hdr;
    if (ca > 0.0002 && u_useColorGrading > 0.5) {
        hdr.r = texture(u_sceneTex, v_uv + centered * ca).r;
        hdr.g = texture(u_sceneTex, v_uv).g;
        hdr.b = texture(u_sceneTex, v_uv - centered * ca).b;
    } else {
        hdr = texture(u_sceneTex, v_uv).rgb;
    }

    if (u_useBloom > 0.5) {
        vec3 tight = texture(u_bloomTightTex, v_uv).rgb;
        float tightW = mix(0.34, 0.14, u_dayFactor);
        hdr += tight * tightW;
        if (u_useWideBloom > 0.5) {
            vec3 wide = texture(u_bloomWideTex, v_uv).rgb;
            float wideW = mix(0.48, 0.16, u_dayFactor);
            hdr += wide * wideW;
        }
    }

    if (u_useVolumetric > 0.5) {
        float rayW = mix(0.72, 0.42, u_dayFactor);
        hdr += texture(u_volRaysTex, v_uv).rgb * rayW;
    }

    vec3 finalCol;
    if (u_useColorGrading > 0.5) {
        vec3 mapped = acesFilm(hdr * u_exposure);
        vec3 srgb = pow(max(mapped, vec3(0.0)), vec3(1.0 / 2.2));
        finalCol = sample3DLut(srgb, u_lutTex);
        // Subtle cinematic vignette (softer in daylight)
        float vig = smoothstep(0.95, 0.28, length(centered * vec2(1.15, 1.05)));
        finalCol *= mix(mix(0.72, 0.88, u_dayFactor), 1.0, vig);
    } else {
        // Bypass ACES + LUT + vignette to showcase raw ungraded output
        finalCol = pow(clamp(hdr * mix(0.78, 0.52, u_dayFactor), 0.0, 1.0), vec3(1.0 / 2.2));
    }

    fragColor = vec4(finalCol, 1.0);
}
"""

        private const val PARTICLE_VERT = """#version 300 es
in vec3 a_position;
in vec4 a_color;

uniform mat4 u_projView;

out vec4 v_color;

void main() {
    v_color = a_color;
    gl_Position = u_projView * vec4(a_position, 1.0);
}
"""

        private const val PARTICLE_FRAG = """#version 300 es
precision mediump float;

in vec4 v_color;

out vec4 fragColor;

void main() {
    fragColor = vec4(v_color.rgb * v_color.a, v_color.a);
}
"""

        private const val GHOST_FRAG = """#version 300 es
precision mediump float;

in vec3 v_worldPos;
in vec3 v_worldNormal;
in vec2 v_uv;
in vec4 v_color;
in vec4 v_tintEmissive;

uniform vec3 u_cameraPos;
uniform float u_time;
uniform float u_reducedMotion;
uniform float u_clipY;

out vec4 fragColor;

void main() {
    if (v_worldPos.y < u_clipY) discard;
    vec3 N = normalize(v_worldNormal);
    vec3 V = normalize(u_cameraPos - v_worldPos);
    float fresnel = pow(max(1.0 - abs(dot(N, V)), 0.001), 2.0);
    float scan = (u_reducedMotion > 0.5)
        ? 0.88
        : (0.76 + 0.24 * sin(v_worldPos.y * 42.0 - u_time * 12.0));
    float baseAlpha = (0.18 + fresnel * 0.44) * scan * clamp(v_tintEmissive.a, 0.4, 1.4);
    vec3 holoCol = mix(v_tintEmissive.rgb, vec3(0.82, 0.98, 1.0), fresnel * 0.65);
    fragColor = vec4(holoCol * (0.95 + fresnel * 0.85), clamp(baseAlpha, 0.10, 0.68));
}
"""
    }
}
