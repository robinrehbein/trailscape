shader_type spatial;
render_mode cull_back, depth_draw_opaque, diffuse_burley, specular_schlick_ggx;

uniform sampler2D albedo_tex : source_color, filter_linear_mipmap_anisotropic;
uniform vec4 albedo_color : source_color = vec4(1.0);
uniform float base_roughness : hint_range(0.0, 1.0) = 0.82;
uniform float grain_scale : hint_range(1.0, 80.0) = 18.0;
uniform float grain_strength : hint_range(0.0, 0.3) = 0.09;
uniform float wetness : hint_range(0.0, 1.0) = 0.0;
uniform float snow_amount : hint_range(0.0, 1.0) = 0.0;

varying vec3 v_world_pos;
varying vec3 v_world_normal;

float hash21(vec2 p) {
	p = fract(p * vec2(123.34, 456.21));
	p += dot(p, p + 45.32);
	return fract(p.x * p.y);
}

float value_noise(vec2 p) {
	vec2 i = floor(p);
	vec2 f = fract(p);
	f = f * f * (3.0 - 2.0 * f);
	float a = hash21(i);
	float b = hash21(i + vec2(1.0, 0.0));
	float c = hash21(i + vec2(0.0, 1.0));
	float d = hash21(i + vec2(1.0, 1.0));
	return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

void vertex() {
	v_world_pos = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
	v_world_normal = normalize((MODEL_MATRIX * vec4(NORMAL, 0.0)).xyz);
}

void fragment() {
	vec4 tex = texture(albedo_tex, UV);
	vec3 col = tex.rgb * albedo_color.rgb * COLOR.rgb;
	vec3 n_geo = normalize(v_world_normal);

	// Distance-faded procedural micro-grain & relief so near asphalt/gravel looks crisp & tactile
	float cam_dist = length(CAMERA_POSITION_WORLD - v_world_pos);
	float near_w = 1.0 - smoothstep(10.0, 38.0, cam_dist);
	float rough = base_roughness;
	vec2 micro_n = vec2(0.0);
	if (near_w > 0.01) {
		vec2 p1 = v_world_pos.xz * grain_scale;
		vec2 p2 = v_world_pos.xz * (grain_scale * 2.7);
		float n1 = value_noise(p1);
		float n2 = value_noise(p2);
		float grain = (n1 * 0.65 + n2 * 0.35) - 0.5;
		col *= (1.0 + grain * grain_strength * near_w);
		rough = clamp(base_roughness - grain * 0.18 * near_w, 0.52, 0.98);
		float n1x = value_noise(p1 + vec2(0.18, 0.0)) - n1;
		float n1z = value_noise(p1 + vec2(0.0, 0.18)) - n1;
		float n2x = value_noise(p2 + vec2(0.24, 0.0)) - n2;
		float n2z = value_noise(p2 + vec2(0.0, 0.24)) - n2;
		micro_n = vec2(n1x * 0.65 + n2x * 0.35, n1z * 0.65 + n2z * 0.35) * (grain_strength * 14.0 * near_w);
	}

	// Wet asphalt & reflective rain puddles
	float puddle = 0.0;
	if (wetness > 0.01) {
		float p1 = value_noise(v_world_pos.xz * 0.16);
		float p2 = value_noise(v_world_pos.xz * 0.42 + vec2(11.3, 7.1));
		puddle = smoothstep(0.46, 0.72, p1 * 0.65 + p2 * 0.35);
		float wet_dark = mix(1.0, 0.56, wetness * (0.65 + 0.35 * puddle));
		col *= wet_dark;
		float wet_rough = mix(0.24, 0.07, puddle);
		rough = mix(rough, wet_rough, wetness);
		SPECULAR = mix(0.50, 0.94, wetness);
	}

	if (snow_amount > 0.01) {
		float s1 = value_noise(v_world_pos.xz * 0.28);
		float s2 = value_noise(v_world_pos.xz * 0.95 + vec2(5.2, 13.7));
		float frost = snow_amount * (0.16 + 0.28 * smoothstep(0.42, 0.82, s1 * 0.65 + s2 * 0.35));
		col = mix(col, vec3(0.74, 0.79, 0.85), frost);
		rough = mix(rough, 0.76, snow_amount * 0.45);
	}

	if (near_w > 0.01) {
		micro_n *= (1.0 - puddle * 0.80 * wetness);
		vec3 p_vec = vec3(-micro_n.x, 0.0, -micro_n.y);
		p_vec -= dot(p_vec, n_geo) * n_geo;
		vec3 n_world = normalize(n_geo + p_vec);
		NORMAL = normalize((VIEW_MATRIX * vec4(n_world, 0.0)).xyz);
	}

	ALBEDO = col;
	ROUGHNESS = rough;
	METALLIC = 0.0;
}
