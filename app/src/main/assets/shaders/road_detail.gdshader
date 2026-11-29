shader_type spatial;
render_mode cull_back, depth_draw_opaque, diffuse_burley, specular_schlick_ggx;

uniform sampler2D albedo_tex : source_color, filter_linear_mipmap_anisotropic;
uniform vec4 albedo_color : source_color = vec4(1.0);
uniform float base_roughness : hint_range(0.0, 1.0) = 0.82;
uniform float grain_scale : hint_range(1.0, 80.0) = 18.0;
uniform float grain_strength : hint_range(0.0, 0.3) = 0.09;

varying vec3 v_world_pos;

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
}

void fragment() {
	vec4 tex = texture(albedo_tex, UV);
	vec3 col = tex.rgb * albedo_color.rgb * COLOR.rgb;

	// Distance-faded procedural micro-grain so near asphalt/gravel looks crisp & tactile
	float cam_dist = length(CAMERA_POSITION_WORLD - v_world_pos);
	float near_w = 1.0 - smoothstep(10.0, 38.0, cam_dist);
	if (near_w > 0.01) {
		float n1 = value_noise(v_world_pos.xz * grain_scale);
		float n2 = value_noise(v_world_pos.xz * (grain_scale * 2.7));
		float grain = (n1 * 0.65 + n2 * 0.35) - 0.5;
		col *= (1.0 + grain * grain_strength * near_w);
		ROUGHNESS = clamp(base_roughness - grain * 0.16 * near_w, 0.55, 0.98);
	} else {
		ROUGHNESS = base_roughness;
	}

	ALBEDO = col;
	METALLIC = 0.0;
}
