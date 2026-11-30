shader_type spatial;
render_mode cull_disabled, depth_draw_opaque, diffuse_burley;

uniform float wind_strength : hint_range(0.0, 0.5) = 0.095;
uniform float wind_speed : hint_range(0.0, 5.0) = 1.85;
uniform float wetness : hint_range(0.0, 1.0) = 0.0;
uniform float snow_amount : hint_range(0.0, 1.0) = 0.0;
uniform float fade_start : hint_range(20.0, 120.0) = 55.0;
uniform float fade_end : hint_range(35.0, 160.0) = 75.0;

varying vec3 v_tint;
varying vec3 v_meta; // x: blade height [0..1], y: is_flower {0,1}, z: dist_fade

vec3 wildflower_palette(float code) {
	if (code < 0.40) {
		return vec3(0.95, 0.92, 0.80); // Chamomile / daisy cream-white
	} else if (code < 0.65) {
		return vec3(0.95, 0.78, 0.22); // Buttercup / dandelion gold
	} else if (code < 0.85) {
		return vec3(0.46, 0.56, 0.88); // Cornflower / meadow sage blue
	}
	return vec3(0.88, 0.44, 0.56); // Red clover / wild poppy pink
}

void vertex() {
	vec3 root_world = (MODEL_MATRIX * vec4(0.0, 0.0, 0.0, 1.0)).xyz;
	vec3 root_view = (VIEW_MATRIX * vec4(root_world, 1.0)).xyz;
	float cam_dist = length(root_view);

	// Per-tuft distance jitter (+/- 3 m) prevents a harsh shrink ring on the horizon
	float dist_jitter = (fract(sin(dot(root_world.xz, vec2(12.9898, 78.233))) * 43758.5453) - 0.5) * 6.0;
	float dist_fade = 1.0 - smoothstep(fade_start + dist_jitter, fade_end + dist_jitter, cam_dist);

	float is_flower = step(0.5, UV.x);
	float flower_code = INSTANCE_CUSTOM.a;
	bool hide_flower = (is_flower > 0.5) && (flower_code < 0.10);

	if (dist_fade <= 0.002 || hide_flower) {
		VERTEX = vec3(0.0);
		v_tint = vec3(0.0);
		v_meta = vec3(0.0);
	} else {
		float raw_h = max(VERTEX.y, 0.0);
		float h_norm = clamp(raw_h / 0.36, 0.0, 1.25);
		// Quadratic height weighting keeps roots locked at VERTEX.y == 0.0
		float sway_w = h_norm * h_norm;

		// Periodic wave frequencies over 256 m floating_origin step avoid phase snaps
		float phase = root_world.x * 0.3926991 + root_world.z * 0.2699806 + TIME * wind_speed;
		float gust = sin(phase) * 0.65 + sin(phase * 1.97 + root_world.z * 0.1472622 - TIME * wind_speed * 0.43) * 0.35;
		float cross_gust = cos(phase * 0.82 + 1.1) * 0.42;

		// Project coherent world-space wind displacement into instance-local XZ space
		vec3 ax = MODEL_MATRIX[0].xyz;
		vec3 az = MODEL_MATRIX[2].xyz;
		float inv_sx2 = 1.0 / max(dot(ax, ax), 0.0001);
		float inv_sz2 = 1.0 / max(dot(az, az), 0.0001);
		vec3 world_disp = vec3(gust, 0.0, cross_gust) * (wind_strength * sway_w);

		VERTEX.x += dot(world_disp, ax) * inv_sx2;
		VERTEX.z += dot(world_disp, az) * inv_sz2;
		VERTEX.y -= min(raw_h * 0.12, length(world_disp.xz) * 0.24);

		// Shrink smoothly toward root (0, 0, 0) beyond fade_start..fade_end
		VERTEX *= dist_fade;

		if (is_flower > 0.5) {
			v_tint = wildflower_palette(flower_code);
		} else {
			// Map INSTANCE_CUSTOM.rgb [0..1] safely to [0.65..1.35] sRGB variation
			v_tint = vec3(0.65) + INSTANCE_CUSTOM.rgb * 0.70;
		}
		v_meta = vec3(clamp(UV.y, 0.0, 1.0), is_flower, dist_fade);
	}
}

void fragment() {
	float h = v_meta.x;
	float is_flower = v_meta.y;

	// sRGB-calibrated vertex COLOR provides base-to-tip AO & petal center shading
	vec3 col = COLOR.rgb * v_tint;
	if (is_flower < 0.5) {
		float root_ao = mix(0.68, 1.08, smoothstep(0.0, 0.85, h));
		col *= root_ao;
	}

	// Rain wetness: darker damp foliage and glossy surface sheen
	float wet_darken = mix(1.0, 0.72, wetness * (1.0 - is_flower * 0.35));
	col *= wet_darken;

	if (snow_amount > 0.01) {
		float tip_frost = smoothstep(0.20, 0.90, h) * (1.0 - is_flower * 0.25);
		col = mix(col, vec3(0.80, 0.85, 0.91), snow_amount * tip_frost * 0.68);
	}

	float dry_rough = mix(0.88, 0.74, h) - is_flower * 0.08;
	float wet_rough = mix(0.32, 0.22, h);

	ALBEDO = clamp(col, vec3(0.0), vec3(0.95));
	ROUGHNESS = clamp(mix(dry_rough, wet_rough, wetness * 0.85), 0.18, 0.94);
	METALLIC = 0.0;
	SPECULAR = mix(0.24, 0.68, wetness);
	BACKLIGHT = ALBEDO * mix(0.26, 0.10, wetness) * (1.0 - is_flower * 0.40);
}
