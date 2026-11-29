shader_type spatial;
render_mode cull_back, depth_draw_opaque, diffuse_burley, specular_schlick_ggx;

uniform vec4 albedo_color : source_color = vec4(0.11, 0.25, 0.33, 1.0);
uniform vec3 sky_tint : source_color = vec3(0.38, 0.64, 0.92);
uniform float wetness : hint_range(0.0, 1.0) = 0.0;
uniform float wave_strength : hint_range(0.0, 0.5) = 0.14;
uniform float wave_speed : hint_range(0.0, 3.0) = 0.65;
uniform float fresnel_power : hint_range(1.0, 8.0) = 4.2;
uniform float reflection_strength : hint_range(0.0, 1.0) = 0.78;
uniform float micro_fade_start : hint_range(20.0, 180.0) = 60.0;
uniform float micro_fade_end : hint_range(80.0, 260.0) = 140.0;

varying vec3 v_world_pos;
varying vec3 v_world_normal;

float hash21(vec2 p) {
	p = fract(p * vec2(123.34, 456.21));
	p += dot(p, p + 45.32);
	return fract(p.x * p.y);
}

vec2 hash22(vec2 p) {
	vec3 p3 = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
	p3 += dot(p3, p3.yzx + 33.33);
	return fract((p3.xx + p3.yz) * p3.zy);
}

// C2 quintic periodic value noise + analytical gradient (dx, dy), wrapping cleanly on period_cells
vec3 periodic_noise_grad(vec2 p, float period_cells) {
	vec2 i = floor(p);
	vec2 f = fract(p);
	vec2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
	vec2 du = 30.0 * f * f * (f * (f - 2.0) + 1.0);

	vec2 i0 = floor(mod(i + 0.5, period_cells));
	vec2 i1 = floor(mod(i + 1.5, period_cells));

	float a = hash21(i0);
	float b = hash21(vec2(i1.x, i0.y));
	float c = hash21(vec2(i0.x, i1.y));
	float d = hash21(i1);

	float k0 = a;
	float k1 = b - a;
	float k2 = c - a;
	float k3 = a - b - c + d;

	float val = k0 + k1 * u.x + k2 * u.y + k3 * u.x * u.y;
	float dx = (k1 + k3 * u.y) * du.x;
	float dy = (k2 + k3 * u.x) * du.y;
	return vec3(val, dx, dy);
}

// Expanding concentric raindrop ring layer, strictly periodic across 256 m
vec2 rain_ring_layer(vec2 xz, float period, float time, vec2 seed_off, float rain_w) {
	float scale = period / 256.0;
	vec2 p = xz * scale + seed_off * 0.37;
	vec2 ip = floor(p);
	vec2 f = fract(p);
	vec2 cell = floor(mod(ip + 0.5, period));

	vec2 rnd = hash22(cell + seed_off);
	float active_mask = step(mix(0.76, 0.20, rain_w), rnd.x);
	if (active_mask < 0.5) {
		return vec2(0.0);
	}

	vec2 center = vec2(0.5) + (rnd - 0.5) * 0.16;
	float phase = hash21(cell + seed_off + vec2(13.7, 29.1));
	float speed = mix(1.05, 1.45, rnd.y);
	float age = fract(time * speed + phase);

	vec2 diff = f - center;
	float d = length(diff);
	float radius = 0.03 + age * 0.29;
	float dr = d - radius;
	float ring_env = exp(-dr * dr * 320.0);
	float life_env = smoothstep(0.0, 0.08, age) * (1.0 - smoothstep(0.38, 1.0, age));
	float cell_edge = smoothstep(0.49, 0.39, max(abs(f.x - 0.5), abs(f.y - 0.5)));
	float amp = sin(dr * 56.0) * ring_env * life_env * cell_edge;
	vec2 dir = diff / max(d, 0.001);
	return dir * (amp * 0.28);
}

void vertex() {
	v_world_pos = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
	v_world_normal = normalize((MODEL_MATRIX * vec4(NORMAL, 0.0)).xyz);
}

void fragment() {
	vec3 n_geo = normalize(v_world_normal);
	float cam_dist = length(CAMERA_POSITION_WORLD - v_world_pos);
	float micro_w = 1.0 - smoothstep(micro_fade_start, micro_fade_end, cam_dist);
	float macro_w = 1.0 - smoothstep(90.0, 260.0, cam_dist);

	// Wrap world XZ to [0, 256) so floating_origin shifts (multiples of 256 m) cause zero jump
	vec2 xz = mod(v_world_pos.xz, 256.0);

	vec2 wave_slope = vec2(0.0);
	if (macro_w > 0.005) {
		// Slow drifting wind-gust patches (16 m cells, 16x16 = 256 m period)
		const float GUST_P = 16.0;
		const float GUST_S = 16.0 / 256.0;
		vec2 gust_scroll = mod(vec2(0.035, 0.022) * TIME * wave_speed, GUST_P);
		float gust_n = periodic_noise_grad(xz * GUST_S + gust_scroll, GUST_P).x;
		float gust = mix(0.62, 1.32, smoothstep(0.25, 0.78, gust_n));

		// Layer 1: Primary scrolling waves (~2.13 m cells), Pythagorean rotation (4/5, 3/5) -> exact integer period per 256 m
		const float CA1 = 0.8;
		const float SA1 = 0.6;
		const float P1 = 24.0;
		const float S1 = 120.0 / 256.0; // 5 * P1 / 256
		vec2 p1 = vec2(CA1 * xz.x - SA1 * xz.y, SA1 * xz.x + CA1 * xz.y) * S1;
		p1 += mod(vec2(0.46, 0.22) * TIME * wave_speed, P1);
		vec2 g1 = periodic_noise_grad(p1, P1).yz;
		vec2 n1_xz = vec2(CA1 * g1.x + SA1 * g1.y, -SA1 * g1.x + CA1 * g1.y);
		wave_slope += n1_xz * (wave_strength * 1.15 * gust * macro_w);

		// Layer 2: Cross-scrolling fine micro-ripples (~0.62 m cells), Pythagorean rotation (-12/13, 5/13), faded past ~140 m
		if (micro_w > 0.005) {
			const float CA2 = -12.0 / 13.0;
			const float SA2 = 5.0 / 13.0;
			const float P2 = 32.0;
			const float S2 = 416.0 / 256.0; // 13 * P2 / 256
			vec2 p2 = vec2(CA2 * xz.x - SA2 * xz.y, SA2 * xz.x + CA2 * xz.y) * S2;
			p2 += mod(vec2(0.85, -0.58) * TIME * wave_speed, P2);
			vec2 g2 = periodic_noise_grad(p2, P2).yz;
			vec2 n2_xz = vec2(CA2 * g2.x + SA2 * g2.y, -SA2 * g2.x + CA2 * g2.y);
			wave_slope += n2_xz * (wave_strength * 0.85 * gust * micro_w);
		}
	}

	// Expanding concentric raindrop ripple rings during rain (wetness > 0.05)
	if (wetness > 0.05 && micro_w > 0.005) {
		float rain_dist_w = 1.0 - smoothstep(22.0, 76.0, cam_dist);
		if (rain_dist_w > 0.005) {
			float rain_w = smoothstep(0.05, 0.45, wetness);
			vec2 rings = rain_ring_layer(xz, 400.0, TIME, vec2(17.3, 41.9), rain_w);
			rings += rain_ring_layer(xz, 320.0, TIME, vec2(73.1, 19.7), rain_w);
			wave_slope += rings * (rain_w * rain_dist_w);
		}
	}

	vec3 p_vec = vec3(-wave_slope.x, 0.0, -wave_slope.y);
	p_vec -= dot(p_vec, n_geo) * n_geo;
	vec3 n_world = normalize(n_geo + p_vec);
	vec3 n_view = normalize((VIEW_MATRIX * vec4(n_world, 0.0)).xyz);
	NORMAL = n_view;

	// Schlick Fresnel sky reflection
	float ndotv = clamp(dot(n_view, normalize(VIEW)), 0.0, 1.0);
	float fresnel = clamp(0.03 + 0.97 * pow(max(1.0 - ndotv, 0.0001), fresnel_power), 0.0, 1.0);

	// Calibrated sRGB water base color: convert linear glTF COLOR_0 when present, else use albedo_color
	vec3 water_base;
	float vcol_sum = COLOR.r + COLOR.g + COLOR.b;
	if (vcol_sum < 2.85) {
		vec3 vcol_srgb = mix(
			COLOR.rgb * 12.92,
			1.055 * pow(max(COLOR.rgb, vec3(0.0001)), vec3(1.0 / 2.4)) - 0.055,
			step(vec3(0.0031308), COLOR.rgb)
		);
		water_base = mix(vcol_srgb, albedo_color.rgb, 0.32);
	} else {
		water_base = albedo_color.rgb;
	}
	water_base *= mix(1.0, 0.84, wetness);

	float refl = fresnel * reflection_strength;
	vec3 surf_col = mix(water_base, sky_tint, refl);

	// Subtle Fresnel sky emission preserves reflections at sunset/dusk and night without washing out noon
	float sky_lum = dot(sky_tint, vec3(0.2126, 0.7152, 0.0722));
	float refl_emit = refl * mix(0.28, 0.18, smoothstep(0.15, 0.70, sky_lum));

	// Low roughness (0.08-0.18): crisp sun glint near camera, softly diffused in rain & distance
	float dist_rough = smoothstep(45.0, 165.0, cam_dist);
	float wave_rough = clamp(length(wave_slope) * 0.16, 0.0, 0.03);
	float rough = clamp(0.085 + wave_rough + wetness * 0.035 + dist_rough * 0.055, 0.08, 0.18);

	ALBEDO = clamp(surf_col, vec3(0.0), vec3(0.95));
	EMISSION = sky_tint * refl_emit;
	ROUGHNESS = rough;
	METALLIC = 0.0;
	SPECULAR = mix(0.68, 0.92, fresnel);
}
