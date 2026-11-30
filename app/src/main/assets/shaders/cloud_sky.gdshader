shader_type sky;

uniform vec3 sky_top_color : source_color = vec3(0.14, 0.40, 0.78);
uniform vec3 sky_horizon_color : source_color = vec3(0.76, 0.85, 0.94);
uniform vec3 ground_color : source_color = vec3(0.22, 0.27, 0.20);
uniform vec3 cloud_color : source_color = vec3(0.98, 0.98, 0.99);
uniform vec3 cloud_shadow_color : source_color = vec3(0.68, 0.76, 0.86);
uniform float cloud_coverage : hint_range(0.0, 1.0) = 0.46;
uniform float night_factor : hint_range(0.0, 1.0) = 0.0;
uniform float winter_factor : hint_range(0.0, 1.0) = 0.0;

float hash(vec2 p) {
	return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453123);
}

float noise(vec2 p) {
	vec2 i = floor(p);
	vec2 f = fract(p);
	f = f * f * (3.0 - 2.0 * f);
	return mix(
		mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x),
		mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x),
		f.y
	);
}

float fbm(vec2 p) {
	float v = 0.0;
	float a = 0.5;
	for (int i = 0; i < 4; i++) {
		v += a * noise(p);
		p = p * 2.04 + vec2(17.1, 31.7);
		a *= 0.5;
	}
	return v;
}

void sky() {
	vec3 dir = normalize(EYEDIR);
	float y = dir.y;

	// Sky & ground gradient
	vec3 col;
	if (y >= 0.0) {
		float h = pow(clamp(y, 0.0, 1.0), 0.52);
		col = mix(sky_horizon_color, sky_top_color, h);
	} else {
		float g = pow(clamp(-y, 0.0, 1.0), 0.35);
		col = mix(sky_horizon_color * 0.88, ground_color, g);
	}

	// Sun disc & warm atmospheric halo
	if (LIGHT0_ENABLED && night_factor < 0.85) {
		float sun_dot = max(dot(dir, LIGHT0_DIRECTION), 0.0);
		float halo = (pow(sun_dot, 8.0) * 0.24 + pow(sun_dot, 64.0) * 0.45) * (1.0 - winter_factor * 0.55);
		float disc = smoothstep(0.9990, 0.9997, sun_dot) * 2.4 * (1.0 - winter_factor * 0.78);
		float sun_vis = clamp(1.0 - night_factor / 0.85, 0.0, 1.0);
		col += LIGHT0_COLOR * (halo + disc) * sun_vis;
	}

	// Soft drifting clouds above horizon
	if (y > 0.03) {
		vec2 uv = dir.xz / (y + 0.18) * 0.65;
		uv += vec2(TIME * 0.007, TIME * 0.003);
		float c = fbm(uv);
		float mask = smoothstep(1.0 - cloud_coverage, 0.92, c) * smoothstep(0.03, 0.22, y);
		float sun_lit = LIGHT0_ENABLED ? clamp(dot(dir, LIGHT0_DIRECTION) * 0.5 + 0.5, 0.0, 1.0) : 0.5;
		vec3 c_col = mix(cloud_shadow_color, cloud_color, mix(0.45, 1.0, sun_lit));
		c_col *= mix(1.0, 0.22, night_factor);
		col = mix(col, c_col, mask * 0.78);
	}

	// Gentle winter mist veil near the horizon
	if (winter_factor > 0.01) {
		float mist_band = 1.0 - smoothstep(0.0, 0.24, abs(y));
		col = mix(col, sky_horizon_color, winter_factor * mist_band * 0.46);
	}

	// Subtle stars at night
	if (night_factor > 0.15 && y > 0.1) {
		vec2 star_uv = floor(dir.xz / (y + 0.05) * 140.0);
		float s = step(0.996, hash(star_uv));
		float star_vis = smoothstep(0.15, 0.55, night_factor);
		col += vec3(0.85, 0.92, 1.0) * s * star_vis * smoothstep(0.1, 0.4, y) * 0.85;
	}

	COLOR = col;
}
