shader_type spatial;
render_mode cull_back, depth_draw_opaque, diffuse_burley, specular_schlick_ggx;

#include "res://shaders/common.gdshaderinc"

uniform sampler2D albedo_tex : source_color, filter_linear_mipmap_anisotropic;
uniform vec4 albedo_color : source_color = vec4(1.0);
uniform float base_roughness : hint_range(0.0, 1.0) = 0.82;
uniform float grain_scale : hint_range(1.0, 80.0) = 18.0;
uniform vec3 surface_tint = vec3(1.0);
uniform float route_lanes = 0.0; // 1: UV.x laeuft quer ueber die Route
uniform float grain_strength : hint_range(0.0, 0.3) = 0.09;
uniform float wetness : hint_range(0.0, 1.0) = 0.0;
uniform float snow_amount : hint_range(0.0, 1.0) = 0.0;

varying vec3 v_world_pos;
varying vec3 v_world_normal;

void vertex() {
	v_world_pos = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
	v_world_normal = normalize((MODEL_MATRIX * vec4(NORMAL, 0.0)).xyz);
}

void fragment() {
	vec2 xz = v_world_pos.xz;
	vec3 col = ts_lin(texture(albedo_tex, UV).rgb) * ts_lin(albedo_color.rgb) * COLOR.rgb * surface_tint;
	vec3 n_geo = normalize(v_world_normal);
	float dist = length(CAMERA_POSITION_WORLD - v_world_pos);

	// Alter Belag: grosse Flecken, ausgebesserte Stellen, Staub
	float m1 = ts_noise(xz, 16.0);
	float m2 = ts_noise(xz + vec2(41.0, 13.0), 4.0);
	float m3 = ts_noise(xz + vec2(7.0, 71.0), 1.0);
	col *= 1.0 + (m1 - 0.5) * 0.22 + (m2 - 0.5) * 0.16 + (m3 - 0.5) * 0.08 * (1.0 - smoothstep(20.0, 60.0, dist));
	col *= mix(vec3(1.03, 1.0, 0.95), vec3(0.98, 1.0, 1.03), m2);

	if (route_lanes > 0.5) {
		// Radspuren glattgefahren und dunkler, Rand staubig, ausgebesserte Rechtecke
		float u = UV.x + (m2 - 0.5) * 0.02;
		float track = exp(-pow((abs(abs(u - 0.5) - 0.25) - 0.115) / 0.050, 2.0));
		col *= 1.0 - 0.13 * track;
		float edge = smoothstep(0.42, 0.56, abs(u - 0.5) + (m3 - 0.5) * 0.05);
		col = mix(col, vec3(0.135, 0.115, 0.085), edge * 0.45);
	}

	// Korn aus der Naehe; blendet aus, bevor es kleiner als ein Pixel wird
	float near_w = 1.0 - smoothstep(3.0, 11.0, dist);
	float rough = base_roughness;
	vec2 grad = vec2(0.0);
	if (near_w > 0.01) {
		float cell = 1.0 / 64.0;
		float g0 = ts_noise(xz, cell);
		float gx = ts_noise(xz + vec2(cell * 0.4, 0.0), cell);
		float gz = ts_noise(xz + vec2(0.0, cell * 0.4), cell);
		col *= 1.0 + (g0 - 0.5) * grain_strength * 1.6 * near_w;
		grad = vec2(gx - g0, gz - g0) * grain_strength * 4.0 * near_w;
		rough -= (g0 - 0.5) * 0.12 * near_w;
	}

	float puddle = 0.0;
	float spec = 0.22;
	if (wetness > 0.01) {
		puddle = smoothstep(0.52, 0.70, m1 * 0.45 + m2 * 0.55);
		col *= mix(1.0, 0.40, wetness * (0.65 + 0.35 * puddle));
		rough = mix(rough, mix(0.26, 0.05, puddle), wetness);
		spec = mix(spec, 0.80, wetness);
		grad *= 1.0 - puddle * 0.9 * wetness;
	}
	if (snow_amount > 0.01) {
		float frost = snow_amount * (0.18 + 0.45 * smoothstep(0.42, 0.78, m2 * 0.65 + m3 * 0.35));
		col = mix(col, vec3(0.62, 0.67, 0.74), frost);
		rough = mix(rough, 0.80, snow_amount * 0.45);
	}

	vec3 bump = vec3(-grad.x, 0.0, -grad.y);
	vec3 n_world = normalize(n_geo + bump - dot(bump, n_geo) * n_geo);
	NORMAL = normalize((VIEW_MATRIX * vec4(n_world, 0.0)).xyz);
	ALBEDO = ts_srgb(min(col, vec3(0.8)));
	ROUGHNESS = clamp(rough, 0.05, 1.0);
	SPECULAR = spec;
}
