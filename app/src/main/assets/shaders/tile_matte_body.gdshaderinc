// Kleinteile der Kacheln: Leitpfosten, Zaeune, Bordsteine, Markierungen, Belagskanten.
// Ersetzt StandardMaterial3D, das lineare Vertexfarben in gl_compatibility als sRGB
// liest (alles Dunkle wurde schwarz) und matte Flaechen den Himmel spiegeln laesst.

#include "res://shaders/common.gdshaderinc"

uniform sampler2D albedo_tex : source_color, filter_linear_mipmap_anisotropic, hint_default_white;
uniform vec4 albedo_color : source_color = vec4(1.0);
uniform vec3 tint = vec3(1.0);
uniform float wetness : hint_range(0.0, 1.0) = 0.0;

varying float v_up;

void vertex() {
	v_up = normalize((MODEL_MATRIX * vec4(NORMAL, 0.0)).xyz).y;
}

void fragment() {
	vec4 tex = texture(albedo_tex, UV);
	vec3 col = ts_lin(tex.rgb) * ts_lin(albedo_color.rgb) * COLOR.rgb * tint;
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
