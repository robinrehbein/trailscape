// Boden: Gelaende (`terrain_detail`) und Randstreifen (`verge_detail`, `verge_fade`).
// Das Luftbild gibt die Farbe vor, vier Detailtexturen die Struktur aus der Naehe.

#include "res://shaders/common.gdshaderinc"

uniform sampler2D albedo_tex : source_color, filter_linear_mipmap_anisotropic;
uniform bool has_albedo_tex = false;
uniform vec4 albedo_color : source_color = vec4(1.0);
uniform float aerial = 0.0; // 1: Textur ist das Luftbild der 256-m-Kachel
uniform float edge_drop = 0.0; // Saum aussen auf den Streifen absenken, sonst schaut im Spalt der Asphalt durch
uniform float gain = 1.0; // hebt den Grassaum am Belag auf den Ton des Streifens

uniform sampler2D meadow_albedo : source_color, filter_linear_mipmap_anisotropic, repeat_enable;
uniform sampler2D meadow_normal : hint_normal, filter_linear_mipmap_anisotropic, repeat_enable;
uniform sampler2D field_albedo : source_color, filter_linear_mipmap_anisotropic, repeat_enable;
uniform sampler2D forest_albedo : source_color, filter_linear_mipmap_anisotropic, repeat_enable;
uniform sampler2D forest_normal : hint_normal, filter_linear_mipmap_anisotropic, repeat_enable;
uniform sampler2D rock_albedo : source_color, filter_linear_mipmap_anisotropic, repeat_enable;
uniform sampler2D rock_normal : hint_normal, filter_linear_mipmap_anisotropic, repeat_enable;

uniform float wetness : hint_range(0.0, 1.0) = 0.0;
uniform float detail_fade_start : hint_range(20.0, 200.0) = 50.0;
uniform float detail_fade_end : hint_range(60.0, 360.0) = 170.0;

varying vec3 v_world_pos;
varying vec3 v_world_normal;

// Mittlere lineare Farbe der Detailtexturen (gemessen).
const vec3 MEADOW_MEAN = vec3(0.063, 0.117, 0.022);
const vec3 FIELD_MEAN = vec3(0.189, 0.115, 0.056);
const vec3 FOREST_MEAN = vec3(0.078, 0.049, 0.015);
const vec3 ROCK_MEAN = vec3(0.248, 0.240, 0.225);

const mat2 ROT = mat2(vec2(0.8, 0.6), vec2(-0.6, 0.8)); // 3-4-5: bleibt auf 256 m periodisch

// Zwei gedrehte Lagen je Textur gegen sichtbare Kacheln.
vec3 detail(sampler2D t, vec2 xz, vec2 dx, vec2 dy, float rep1, float rep2, float w) {
	float s1 = rep1 / 256.0;
	float s2 = rep2 / 256.0;
	return mix(
		textureGrad(t, xz * s1, dx * s1, dy * s1).rgb,
		textureGrad(t, ROT * xz * s2, ROT * dx * s2, ROT * dy * s2).rgb, w);
}

void vertex() {
#ifdef TS_GROUND_FADE
	VERTEX.y -= edge_drop * step(0.9, UV.y);
#endif
	v_world_pos = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
	v_world_normal = normalize((MODEL_MATRIX * vec4(NORMAL, 0.0)).xyz);
}

void fragment() {
	vec3 dwdx = dFdx(v_world_pos);
	vec3 dwdy = dFdy(v_world_pos);
	vec2 xz = v_world_pos.xz;

	vec2 uv = UV;
#ifdef TS_GROUND_FADE
	// Quer zum Weg nie umbrechen: sonst mischt sich die durchsichtige Gegenkante als helle Linie ein.
	uv.y = clamp(uv.y, 0.03, 0.94);
#endif
	if (aerial > 0.5) {
		// Aus der Naehe ist das Luftbild unscharf: Farbgrenzen mit feinem Rauschen ausfransen.
		float fray = 1.0 - smoothstep(60.0, 180.0, length(CAMERA_POSITION_WORLD - v_world_pos));
		if (fray > 0.0) {
			vec2 w = vec2(ts_noise(xz, 1.0), ts_noise(xz + vec2(19.0, 83.0), 1.0)) - 0.5;
			w += (vec2(ts_noise(xz + vec2(5.0, 3.0), 0.25), ts_noise(xz + vec2(61.0, 29.0), 0.25)) - 0.5) * 0.7;
			uv += w * fray * 1.3 / 256.0;
		}
	}
	vec4 tex = has_albedo_tex ? textureGrad(albedo_tex, uv, dFdx(UV), dFdy(UV)) : vec4(1.0);
	vec3 base = ts_natural_albedo(ts_lin(tex.rgb) * ts_lin(albedo_color.rgb) * COLOR.rgb * gain);

	vec3 n_geo = normalize(v_world_normal);
	// Helle, fast farblose Flaechen in der Ebene sind auf dem Luftbild ausgeblichene Wiesen
	// und Hoefe, kein Kalkfels: abdunkeln und Richtung trockenes Gras ziehen.
	float bl = ts_lum(base);
	float pale = smoothstep(0.11, 0.21, bl) * smoothstep(0.93, 0.985, n_geo.y);
	base = mix(base, vec3(0.125, 0.140, 0.062) * mix(0.8, 1.25, smoothstep(0.1, 0.3, bl)), pale * 0.72);
	// Fels und Hang: grauer Kalk statt Creme
	float slope_pale = smoothstep(0.12, 0.24, bl) * (1.0 - pale);
	base = mix(base, vec3(0.215, 0.205, 0.178) * (bl / 0.22), slope_pale * 0.55) * mix(1.0, 0.80, slope_pale);
	float dist = length(CAMERA_POSITION_WORLD - v_world_pos);
	float near_w = 1.0 - smoothstep(detail_fade_start, detail_fade_end, dist);

	// Bodenart aus Farbe und Neigung
	float mx = max(base.r, max(base.g, base.b));
	float inv = 1.0 / max(mx, 0.002);
	float lum = ts_lum(base);
	float green = (base.g - base.r) * inv;
	float sat = (mx - min(base.r, min(base.g, base.b))) * inv;
	float steep = smoothstep(0.90, 0.72, n_geo.y);
	float w_rock = max(steep, smoothstep(0.42, 0.20, sat) * smoothstep(0.13, 0.22, lum));
	float w_soil = smoothstep(-0.02, -0.22, green) * (1.0 - w_rock) * smoothstep(0.90, 0.985, n_geo.y);
	float w_forest = smoothstep(0.055, 0.030, lum) * (1.0 - w_rock) * (1.0 - w_soil);
	float w_meadow = max(0.0, 1.0 - w_rock - w_soil - w_forest);

	// Grosse und mittlere Flecken: bricht glatte Wiesen auch weit weg auf
	float m1 = ts_noise(xz, 32.0);
	float m2 = ts_noise(xz + vec2(37.0, 91.0), 8.0);
	float m3 = ts_noise(xz + vec2(11.0, 53.0), 2.0);
	float macro = (m1 - 0.5) * 0.20 + (m2 - 0.5) * 0.18 + (m3 - 0.5) * 0.16 * (1.0 - smoothstep(60.0, 220.0, dist));
	vec3 col = base * (1.0 + macro);
	// Gestruepp und Rinnen am Hang; ueber die Hoehe versetzt, damit nichts nach unten verzieht.
	float hill = smoothstep(0.975, 0.86, n_geo.y);
	if (hill > 0.01 && aerial > 0.5) {
		vec2 hp = xz + v_world_pos.y * vec2(0.62, 0.37);
		float far = 1.0 - smoothstep(250.0, 900.0, dist);
		float scrub = ts_noise(hp, 2.0) * 0.45 + ts_noise(hp + vec2(3.0, 9.0), 1.0) * 0.25 + ts_noise(hp, 16.0) * 0.30;
		float s = smoothstep(0.53, 0.63, scrub) * hill * far;
		col = mix(col, vec3(0.062, 0.076, 0.030) * (0.7 + 0.6 * m3), s * 0.72);
		float gully = smoothstep(0.42, 0.24, ts_noise(hp + vec2(40.0, 0.0), 8.0)) * hill;
		col *= 1.0 - 0.35 * gully;
	}
	// Trockene Halme: gelblicher Stich in einzelnen Flecken
	col *= mix(vec3(1.0), vec3(1.16, 1.02, 0.86), w_meadow * smoothstep(0.45, 0.85, m2 * 0.6 + m1 * 0.4));

	float rough = 0.95;
	vec3 bump = vec3(0.0);
	if (near_w > 0.004) {
		vec2 dx = dwdx.xz;
		vec2 dy = dwdy.xz;
		float mixw = 0.25 + 0.5 * m2;
		vec3 ratio = vec3(0.0);
		vec3 own = vec3(0.0);
		if (w_meadow > 0.02) {
			vec3 t = ts_lin(detail(meadow_albedo, xz, dx, dy, 150.0, 60.0, mixw));
			ratio += t / MEADOW_MEAN * w_meadow;
			own += t * (lum / 0.099) * w_meadow;
			vec2 nm = detail(meadow_normal, xz, dx, dy, 150.0, 60.0, mixw).rg * 2.0 - 1.0;
			bump += vec3(nm.x, 0.0, -nm.y) * 0.55 * w_meadow;
		}
		if (w_soil > 0.02) {
			vec3 t = ts_lin(detail(field_albedo, xz, dx, dy, 60.0, 35.0, 0.5));
			ratio += mix(vec3(1.0), t / FIELD_MEAN, 0.32) * w_soil;
			own += base * w_soil;
		}
		if (w_forest > 0.02) {
			vec3 t = ts_lin(detail(forest_albedo, xz, dx, dy, 100.0, 45.0, mixw));
			ratio += t / FOREST_MEAN * w_forest;
			own += t * (max(lum, 0.036) / 0.053) * w_forest;
			vec2 nm = detail(forest_normal, xz, dx, dy, 100.0, 45.0, mixw).rg * 2.0 - 1.0;
			bump += vec3(nm.x, 0.0, -nm.y) * 0.6 * w_forest;
		}
		if (w_rock > 0.02) {
			// Von oben und — an Waenden — von der Seite projiziert
			vec3 t = ts_lin(detail(rock_albedo, xz, dx, dy, 50.0, 20.0, mixw));
			vec2 nm = detail(rock_normal, xz, dx, dy, 50.0, 20.0, mixw).rg * 2.0 - 1.0;
			vec3 rb = vec3(nm.x, 0.0, -nm.y);
			if (steep > 0.05) {
				bool fz = abs(n_geo.z) > abs(n_geo.x);
				vec2 wuv = fz ? v_world_pos.xy : v_world_pos.zy;
				vec2 wdx = fz ? dwdx.xy : dwdx.zy;
				vec2 wdy = fz ? dwdy.xy : dwdy.zy;
				t = mix(t, ts_lin(detail(rock_albedo, wuv, wdx, wdy, 50.0, 20.0, mixw)), steep);
				vec2 wn = detail(rock_normal, wuv, wdx, wdy, 50.0, 20.0, mixw).rg * 2.0 - 1.0;
				rb = mix(rb, fz ? vec3(wn.x, wn.y, 0.0) : vec3(0.0, wn.y, wn.x), steep);
			}
			ratio += mix(vec3(1.0), t / ROCK_MEAN, 0.75) * w_rock;
			own += base * w_rock;
			bump += rb * 0.7 * w_rock;
			rough = mix(rough, 0.88, w_rock);
		}
		ratio = clamp(ratio, vec3(0.25), vec3(2.6));
		vec3 near_col = mix(col * ratio, own * (1.0 + macro), 0.38);
		// Die Wiesentextur ist sattgruen; im Licht stehende Wiesen sind matter und gelblicher.
		near_col = mix(near_col, ts_lum(near_col) * vec3(0.98, 1.06, 0.46), 0.42 * w_meadow);
		col = mix(col, near_col, near_w);
		bump *= near_w * (1.0 - smoothstep(25.0, 110.0, dist));
	}

	if (wetness > 0.01) {
		float damp = smoothstep(0.42, 0.78, m2 * 0.65 + m3 * 0.35);
		col *= mix(1.0, 0.60, wetness * (0.70 + 0.30 * damp));
		rough = mix(rough, mix(0.62, 0.34, damp), wetness * 0.85);
	}
	if (snow_amount > 0.01) {
		float patch_w = smoothstep(0.24, 0.72, m2 * 0.6 + m3 * 0.4);
		float cover = snow_amount * smoothstep(0.48, 0.86, n_geo.y) * (0.55 + 0.45 * patch_w);
		col = mix(col, vec3(0.70, 0.75, 0.83), cover * 0.86);
	}

	vec3 n_world = normalize(n_geo + bump - dot(bump, n_geo) * n_geo);
	NORMAL = normalize((VIEW_MATRIX * vec4(n_world, 0.0)).xyz);
	ALBEDO = ts_srgb(min(col, vec3(0.8)));
	ROUGHNESS = rough;
	// Gras und Erde glaenzen trocken nicht: Spiegelanteil machte Wiesen am Horizont grauweiss.
	SPECULAR = mix(0.06, 0.45, wetness);
#ifdef TS_GROUND_FADE
	ALPHA = tex.a * albedo_color.a * COLOR.a;
#endif
}
