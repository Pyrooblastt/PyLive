/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * PyLive Mod - Copyright (C) 2026 Pyrooblastt
 * Adapted from DangoMusic by Sorihiko (https://github.com/Sorihiko/DangoMusic),
 * originally licensed under GPL-3.0. Modified for PyLive (2026).
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * See the LICENSE and NOTICE files in the project root for details.
 */
#version 150

out vec4 fragColor;

uniform vec2 u_ScreenSize;   // physical framebuffer size
uniform vec4 u_Bounds;       // x, y, w, h in physical pixels (top-left origin)
uniform float u_Radius;      // corner radius in physical pixels
uniform float u_GuiScale;    // current Minecraft GUI scale

uniform sampler2D u_Soft;    // 1/4 res soft blur
uniform sampler2D u_Frost;   // 1/8 res frost blur
uniform float u_FrostMix;    // 0 = clear, 1 = frosted

uniform vec4 u_Tint;         // rgb = tint color, a = tint mix
uniform float u_MaxLuma;     // adaptive luma cap for readable white text
uniform float u_Saturation;
uniform float u_Refraction;  // physical px refraction offset
uniform float u_Bevel;       // physical px lens bevel width
uniform float u_Dispersion;  // RGB chromatic dispersion factor
uniform float u_Highlight;   // specular rim intensity
uniform float u_Opacity;

in vec2 uv;

float sdRoundBox(vec2 p, vec2 b, float r) {
    vec2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

float luma(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

vec3 sampleBackdrop(vec2 screenPos) {
    vec2 sampleUv = vec2(screenPos.x / u_ScreenSize.x, 1.0 - screenPos.y / u_ScreenSize.y);
    sampleUv = clamp(sampleUv, vec2(0.001), vec2(0.999));
    return mix(texture(u_Soft, sampleUv).rgb, texture(u_Frost, sampleUv).rgb, u_FrostMix);
}

void main() {
    vec2 screenPos = vec2(uv.x * u_ScreenSize.x, (1.0 - uv.y) * u_ScreenSize.y);
    vec2 halfSize = u_Bounds.zw * 0.5;
    vec2 p = screenPos - u_Bounds.xy - halfSize;
    float r = min(u_Radius, min(halfSize.x, halfSize.y));

    float d = sdRoundBox(p, halfSize, r);
    float aa = max(fwidth(d), 1.0);
    float mask = 1.0 - smoothstep(-aa, 0.0, d);
    if (mask <= 0.0) discard;

    // Surface normal via SDF gradient
    float e = max(0.5 * u_GuiScale, 0.5);
    vec2 g = vec2(
        sdRoundBox(p + vec2(e, 0.0), halfSize, r) - sdRoundBox(p - vec2(e, 0.0), halfSize, r),
        sdRoundBox(p + vec2(0.0, e), halfSize, r) - sdRoundBox(p - vec2(0.0, e), halfSize, r)
    );
    vec2 n = length(g) > 1e-5 ? normalize(g) : vec2(0.0);

    // Quadratic liquid-glass lens bend + RGB chromatic dispersion
    float t = clamp(-d / max(u_Bevel, 1.0), 0.0, 1.0);
    float edge = 1.0 - t;
    float bend = edge * edge;
    vec2 off = -n * bend * u_Refraction;

    vec3 col;
    col.r = sampleBackdrop(screenPos + off * (1.0 + u_Dispersion)).r;
    col.g = sampleBackdrop(screenPos + off).g;
    col.b = sampleBackdrop(screenPos + off * (1.0 - u_Dispersion)).b;

    // Saturation boost + adaptive luma clamp + subtle tint
    float l = luma(col);
    col = max(mix(vec3(l), col, u_Saturation), 0.0);
    l = luma(col);
    if (l > u_MaxLuma) col *= u_MaxLuma / l;
    col = mix(col, u_Tint.rgb, u_Tint.a);

    // Dual-layer top soft sheen + subtle bottom bounce (iCraft-inspired liquid optics)
    float fy = (p.y + halfSize.y) / max(u_Bounds.w, 1.0);
    float topSheen = pow(clamp(1.0 - fy, 0.0, 1.0), 1.6) * 0.048;
    float bottomBounce = pow(clamp(fy, 0.0, 1.0), 3.0) * 0.018;
    col += vec3((topSheen + bottomBounce) * u_Highlight);

    // Crisp Fresnel rim + directional liquid glare
    vec2 L = normalize(vec2(-0.55, -0.83));
    float facing = dot(n, L);
    float light = pow(max(facing, 0.0), 1.35) + 0.38 * pow(max(-facing, 0.0), 1.5);
    float rim = 1.0 - smoothstep(0.0, 1.25 * u_GuiScale, -d);
    float fresnel = pow(edge, 3.2) * 0.17;
    col += vec3(rim * (0.14 + 0.82 * light) + fresnel * (0.28 + 0.72 * light)) * u_Highlight;

    fragColor = vec4(clamp(col, 0.0, 1.0), mask * u_Opacity);
}
