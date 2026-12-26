// Kleinteile der Kacheln: Leitpfosten, Zaeune, Bordsteine, Markierungen, Belagskanten.
// Ersetzt StandardMaterial3D, das lineare Vertexfarben in gl_compatibility als sRGB
// liest (alles Dunkle wurde schwarz) und matte Flaechen den Himmel spiegeln laesst.

#include "res://shaders/common.gdshaderinc"

uniform sampler2D albedo_tex : source_color, filter_linear_mipmap_anisotropic, hint_default_white;
uniform vec4 albedo_color : source_color = vec4(1.0);
uniform vec3 tint = vec3(1.0);
uniform float wetness : hint_range(0.0, 1.0) = 0.0;

varying float v_up;
varying vec3 v_pos;

void vertex() {
	v_pos = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
	v_up = normalize((MODEL_MATRIX * vec4(NORMAL, 0.0)).xyz).y;
}

void fragment() {
	vec4 tex = texture(albedo_tex, UV);
	vec3 col = ts_lin(tex.rgb) * ts_lin(albedo_color.rgb) * COLOR.rgb * tint;
	float leafy = smoothstep(1.15, 1.5, col.g / max(max(col.r, col.b), 0.001));
	if (leafy > 0.01) {
		// Gruene Kaesten sind Hecken: Blattwerk aufpraegen, Farbe wie das uebrige Laub
		vec2 p1 = v_pos.xz + v_pos.y * vec2(0.73, 0.41);
		vec2 p2 = v_pos.zx + v_pos.y * vec2(-0.37, 0.83);
		float n = ts_noise(p1, 0.5) * 0.35 + ts_noise(p2, 0.125) * 0.40 + ts_noise(p1, 0.0625) * 0.25;
		col = mix(col, vec3(0.056, 0.072, 0.025) * (0.25 + 1.5 * n * n * 1.8), leafy);
	}
	col *= mix(1.0, 0.65, wetness);
	col = mix(col, vec3(0.68, 0.73, 0.80), snow_amount * smoothstep(0.45, 0.9, v_up) * 0.55);
	float a = tex.a * albedo_color.a * COLOR.a;
#ifdef TS_BLEND
	ALPHA = a;
#else
	if (a < 0.5) {
		discard;
	}
#endif
	ALBEDO = ts_srgb(min(col, vec3(0.8)));
	ROUGHNESS = mix(0.85, 0.40, wetness);
	SPECULAR = 0.25;
}
