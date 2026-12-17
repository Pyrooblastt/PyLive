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

uniform sampler2D u_Texture;
uniform vec2 u_Direction;

in vec2 uv;

void main() {
    vec3 c = texture(u_Texture, uv).rgb * 0.2270270270;
    c += texture(u_Texture, uv + u_Direction * 1.3846153846).rgb * 0.3162162162;
    c += texture(u_Texture, uv - u_Direction * 1.3846153846).rgb * 0.3162162162;
    c += texture(u_Texture, uv + u_Direction * 3.2307692308).rgb * 0.0702702703;
    c += texture(u_Texture, uv - u_Direction * 3.2307692308).rgb * 0.0702702703;
    fragColor = vec4(c, 1.0);
}
