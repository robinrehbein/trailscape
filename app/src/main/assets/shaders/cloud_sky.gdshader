shader_type sky;

#include "res://shaders/common.gdshaderinc"

uniform vec3 sky_top_color : source_color = vec3(0.16, 0.36, 0.70);
uniform vec3 sky_horizon_color : source_color = vec3(0.74, 0.83, 0.92);
uniform vec3 ground_color : source_color = vec3(0.30, 0.32, 0.24);
uniform vec3 cloud_color : source_color = vec3(0.98, 0.98, 0.99);
uniform vec3 cloud_shadow_color : source_color = vec3(0.68, 0.76, 0.86);
uniform float cloud_coverage : hint_range(0.0, 1.0) = 0.46;
uniform float night_factor : hint_range(0.0, 1.0) = 0.0;
uniform float winter_factor : hint_range(0.0, 1.0) = 0.0;

float vnoise(vec2 p) {
	vec2 i = floor(p);
	vec2 f = p - i;
	f = f * f * (3.0 - 2.0 * f);
	return mix(
		mix(ts_hash21(i), ts_hash21(i + vec2(1.0, 0.0)), f.x),
		mix(ts_hash21(i + vec2(0.0, 1.0)), ts_hash21(i + vec2(1.0, 1.0)), f.x),
		f.y);
}

float fbm(vec2 p, int octaves) {
	float v = 0.0;
	float a = 0.5;
	for (int i = 0; i < octaves; i++) {
		v += a * vnoise(p);
		p = mat2(vec2(0.8, 0.6), vec2(-0.6, 0.8)) * p * 2.07 + vec2(17.1, 31.7);
		a *= 0.5;
	}
	return v;
}

// Dichte einer Haufenwolke: grosse Form minus Ausfransung.
float cumulus(vec2 p, float cover, int octaves) {
	float shape = fbm(p, 3) * 1.14;
	float edge = fbm(p * 3.1 + vec2(5.2, 1.3), octaves);
	return clamp((shape + (edge - 0.5) * 0.34 - (1.0 - cover)) * 3.6, 0.0, 1.0);
}

void sky() {
	vec3 dir = normalize(EYEDIR);
	float y = dir.y;
	float day = clamp(1.0 - night_factor / 0.85, 0.0, 1.0);

	vec3 col = ts_clear_sky(dir, sky_top_color, sky_horizon_color);
	if (y < 0.0) {
		col = mix(sky_horizon_color * 0.80, ground_color, smoothstep(0.0, 0.22, -y));
	}

	if (AT_CUBEMAP_PASS) {
		// Nur Umgebungslicht: ohne Sonne und Wolkendetails ruhig und billig. Wolken
		// hellen den Himmel im Mittel auf und nehmen ihm Blau.
		COLOR = mix(col, vec3(ts_lum(col)) * vec3(1.06, 1.0, 0.94), y > 0.0 ? 0.42 : 0.10);
	} else {
		float sun_dot = LIGHT0_ENABLED ? max(dot(dir, LIGHT0_DIRECTION), 0.0) : 0.0;
		if (LIGHT0_ENABLED) {
			float halo = pow(sun_dot, 6.0) * 0.10 + pow(sun_dot, 48.0) * 0.22 + pow(sun_dot, 600.0) * 0.8;
			col += LIGHT0_COLOR * halo * day * (1.0 - winter_factor * 0.55);
		}

		// Sterne nur, wo keine Wolken stehen (unten ueberdeckt)
		if (night_factor > 0.15 && y > 0.05) {
			vec2 suv = dir.xz / (y + 0.35) * 90.0;
			vec2 cell = floor(suv);
			float h = ts_hash21(cell);
			float d = length(fract(suv) - 0.5 - (ts_hash22(cell) - 0.5) * 0.6);
			float star = step(0.985, h) * smoothstep(0.16, 0.0, d) * (0.4 + 0.6 * fract(h * 531.0));
			col += vec3(0.85, 0.92, 1.0) * star * smoothstep(0.15, 0.6, night_factor) * smoothstep(0.05, 0.3, y);
		}

		if (y > 0.015) {
			vec2 drift = vec2(TIME * 0.0045, TIME * 0.0018);
			// Schleierwolken hoch oben
			vec2 cuv = dir.xz / (y + 0.10) * vec2(0.34, 1.05);
			float cirrus = smoothstep(0.52, 0.86, fbm(cuv + drift * 0.4, 5)) * smoothstep(0.06, 0.35, y);
			col = mix(col, cloud_color, cirrus * 0.34);

			// Haufenwolken; zur Sonne hin duenner = heller (ein Schritt statt Strahlverfolgung)
			vec2 uv = dir.xz / (y + 0.085) * 0.62 + drift;
			float cover = mix(0.30, 0.86, cloud_coverage);
			float d0 = cumulus(uv, cover, 5);
			if (d0 > 0.002) {
				vec2 to_sun = LIGHT0_ENABLED ? normalize(LIGHT0_DIRECTION.xz + vec2(1e-4)) : vec2(1.0, 0.0);
				float d1 = cumulus(uv + to_sun * 0.13, cover, 3);
				float lit = clamp(1.0 - d1 * 0.78 - d0 * 0.16, 0.0, 1.0);
				vec3 c_col = mix(cloud_shadow_color, cloud_color * 1.06, lit);
				c_col += LIGHT0_COLOR * pow(sun_dot, 12.0) * (1.0 - d0) * 0.55 * day;
				float a = smoothstep(0.0, 0.55, d0);
				// Zum Horizont hin versinken Wolken im Dunst.
				float haze = smoothstep(0.015, 0.20, y);
				c_col = mix(sky_horizon_color, c_col, 0.25 + 0.75 * haze);
				col = mix(col, c_col, a * smoothstep(0.015, 0.09, y) * 0.94);
			}
		}

		if (winter_factor > 0.01) {
			col = mix(col, sky_horizon_color, winter_factor * (1.0 - smoothstep(0.0, 0.24, abs(y))) * 0.46);
		}

		// Sonnenscheibe zuletzt
		if (LIGHT0_ENABLED) {
			float disc = smoothstep(0.99985, 0.99994, sun_dot);
			col += LIGHT0_COLOR * disc * 6.0 * day * (1.0 - cloud_coverage * 0.8);
		}
		COLOR = col;
	}
}
