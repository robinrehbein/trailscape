shader_type spatial;
render_mode cull_disabled, depth_draw_opaque, specular_disabled, alpha_to_coverage;

#include "res://shaders/common.gdshaderinc"

// Grasbueschel am Wegrand: gekreuzte Karten plus einzelne Blueten.
// INSTANCE_CUSTOM.rgb ist die Farbe des Bodens darunter (linear, aus dem Luftbild),
// .a waehlt eine Bluete (< 0,1: keine). UV.x < 0 kennzeichnet Bluetenflaechen.

uniform sampler2D blades_tex : source_color, filter_linear_mipmap_anisotropic, repeat_disable;
uniform float wind_strength : hint_range(0.0, 0.5) = 0.06;
uniform float wind_speed : hint_range(0.0, 5.0) = 1.85;
uniform float wetness : hint_range(0.0, 1.0) = 0.0;
uniform float snow_amount : hint_range(0.0, 1.0) = 0.0;
uniform float fade_start : hint_range(20.0, 120.0) = 45.0;
uniform float fade_end : hint_range(35.0, 160.0) = 85.0;

varying vec3 v_col;
varying vec3 v_world;
varying float v_h;

vec3 wildflower_palette(float code) {
	if (code < 0.40) {
		return vec3(0.62, 0.60, 0.50); // Margerite
	} else if (code < 0.65) {
		return vec3(0.62, 0.42, 0.03); // Loewenzahn
	} else if (code < 0.85) {
		return vec3(0.17, 0.18, 0.50); // Wiesensalbei
	}
	return vec3(0.45, 0.10, 0.20); // Rotklee
}

void vertex() {
	vec3 root = MODEL_MATRIX[3].xyz;
	float cam_dist = length(CAMERA_POSITION_WORLD - root);
	float rnd = ts_hash21(mod(floor(root.xz * 8.0), 2048.0));
	float fade = 1.0 - smoothstep(fade_start, fade_end, cam_dist + (rnd - 0.5) * 24.0);
	bool is_flower = UV.x < -0.5;
	v_h = UV.y;
	if (fade <= 0.002 || (is_flower && INSTANCE_CUSTOM.a < 0.10)) {
		VERTEX = vec3(0.0);
		v_col = vec3(0.0);
	} else {
		vec3 wp = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
		float ph = (wp.x * 16.0 + wp.z * 11.0) * (TAU / 256.0) - TIME * wind_speed;
		float gust = sin(ph) * 0.6 + sin(ph * 2.0 + wp.z * (TAU * 9.0 / 256.0) - TIME * 0.7) * 0.4;
		vec3 d = vec3(gust + 0.35, 0.0, gust * 0.45) * wind_strength * UV.y * UV.y;
		d.y = -length(d.xz) * 0.25;
		VERTEX += d * mat3(MODEL_MATRIX) / max(dot(MODEL_MATRIX[1].xyz, MODEL_MATRIX[1].xyz), 0.0001);
		VERTEX.y *= fade * (1.0 - 0.55 * snow_amount); // Schnee drueckt die Halme nieder
		// Unten der Boden, oben heller; ausgeblendet wird in den Bodenton.
		v_col = is_flower ? wildflower_palette(INSTANCE_CUSTOM.a) * COLOR.rgb
			: INSTANCE_CUSTOM.rgb * COLOR.rgb * mix(1.0, mix(1.0, 1.30, UV.y), fade);
	}
	v_world = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
	NORMAL = vec3(0.0, 1.0, 0.0);
}

void fragment() {
	vec3 col = v_col;
	if (UV.x > -0.5) {
		vec2 uv = vec2(UV.x, 1.0 - UV.y);
		vec4 tex = texture(blades_tex, uv);
		vec2 px = max(abs(dFdx(uv)), abs(dFdy(uv))) * vec2(512.0, 128.0);
		float a = tex.a * (1.0 + 0.14 * max(0.0, log2(max(max(px.x, px.y), 0.0001))));
		// Von oben oder von der Kante gesehen sind Karten nur Striche.
		vec3 fn = cross(dFdx(v_world), dFdy(v_world));
		a *= smoothstep(0.06, 0.28, abs(dot(normalize(fn + vec3(1e-9)), normalize(CAMERA_POSITION_WORLD - v_world))));
		a = clamp((a - 0.5) / max(fwidth(a), 0.02) + 0.5, 0.0, 1.0);
		if (a < 0.04) {
			discard;
		}
		ALPHA = a;
		ALPHA_SCISSOR_THRESHOLD = 0.04;
		col *= mix(vec3(1.0), ts_lin(tex.rgb) * 2.2, 0.75 * smoothstep(0.0, 0.7, v_h));
	}
	col *= mix(1.0, 0.68, wetness);
	if (snow_amount > 0.01) {
		col = mix(col, vec3(0.66, 0.71, 0.79), snow_amount * smoothstep(-0.3, 0.7, v_h) * 0.72);
	}
	ALBEDO = ts_srgb(min(col, vec3(0.8)));
	NORMAL = normalize((VIEW_MATRIX * vec4(0.0, 1.0, 0.0, 0.0)).xyz);
	ROUGHNESS = 0.95;
	SPECULAR = 0.0;
}

void light() {
	// Halme leuchten im Gegenlicht
	float through = pow(max(dot(VIEW, -LIGHT), 0.0), 3.0) * 0.6 * v_h;
	DIFFUSE_LIGHT += LIGHT_COLOR / PI * ATTENUATION
		* (max(dot(NORMAL, LIGHT), 0.0) + vec3(1.2, 1.1, 0.5) * through);
}
