shader_type spatial;
render_mode cull_back, depth_draw_opaque, diffuse_burley, specular_schlick_ggx;

uniform vec3 core_color : source_color = vec3(0.40, 0.86, 0.98);
uniform vec3 rim_color : source_color = vec3(0.16, 0.95, 1.0);
uniform float base_alpha : hint_range(0.05, 0.9) = 0.32;
uniform float rim_alpha_boost : hint_range(0.0, 0.9) = 0.50;
uniform float rim_power : hint_range(1.0, 6.0) = 2.5;
uniform float base_emit : hint_range(0.0, 2.0) = 0.22;
uniform float rim_emit : hint_range(0.0, 4.0) = 1.25;

void fragment() {
	float ndotv = clamp(dot(normalize(NORMAL), normalize(VIEW)), 0.0, 1.0);
	float rim = pow(max(1.0 - ndotv, 0.0), rim_power);

	ALBEDO = mix(core_color, rim_color, rim * 0.72);
	ROUGHNESS = 0.26;
	METALLIC = 0.06;
	SPECULAR = 0.65;
	EMISSION = rim_color * (base_emit + rim * rim_emit);
	ALPHA = clamp(base_alpha + rim * rim_alpha_boost, 0.0, 0.90);
}
