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

in vec2 a_Pos;
in vec2 a_Uv;

out vec2 uv;

void main() {
    uv = a_Uv;
    gl_Position = vec4(a_Pos, 0.0, 1.0);
}
