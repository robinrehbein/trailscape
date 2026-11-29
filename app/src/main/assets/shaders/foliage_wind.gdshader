shader_type spatial;
render_mode cull_disabled, depth_draw_opaque, diffuse_burley, specular_schlick_ggx;

uniform sampler2D albedo_tex : source_color, filter_linear_mipmap_anisotropic;
uniform vec4 albedo_color : source_color = vec4(1.0);
uniform float alpha_scissor : hint_range(0.0, 1.0) = 0.45;
uniform float wind_strength : hint_range(0.0, 0.5) = 0.14;
uniform float wind_speed : hint_range(0.0, 5.0) = 1.65;
uniform vec3 backlight_color : source_color = vec3(0.28, 0.42, 0.14);

void vertex() {
	vec3 world_pos = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
	// Sway stronger higher up in the canopy; keep trunk base grounded
	float height_factor = clamp(VERTEX.y * 0.16, 0.0, 1.4);
	float phase = world_pos.x * 0.35 + world_pos.z * 0.27 + TIME * wind_speed;
	float gust = sin(phase) * 0.65 + sin(phase * 2.13 + world_pos.y * 0.5) * 0.35;
	VERTEX.x += gust * wind_strength * height_factor;
	VERTEX.z += cos(phase * 0.85) * wind_strength * 0.6 * height_factor;
}

void fragment() {
	vec4 tex = texture(albedo_tex, UV);
	ALBEDO = tex.rgb * albedo_color.rgb * COLOR.rgb;
	ALPHA = tex.a * albedo_color.a;
	ALPHA_SCISSOR_THRESHOLD = alpha_scissor;
	ROUGHNESS = 0.82;
	METALLIC = 0.0;
	BACKLIGHT = backlight_color;
}
