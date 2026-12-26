#include "res://shaders/common.gdshaderinc"

// Laub, Nadeln, Gebuesch: Karten aus dem Baumatlas (nah: trees.glb, fern:
// in die Kachel gebacken). Die Normalen der Karten sind kugelig aufgeweicht und
// zeigen vom Stamm weg — sie duerfen auf Rueckseiten NICHT umgedreht werden,
// sonst wird die halbe Krone schwarz.

uniform sampler2D albedo_tex : source_color, filter_linear_mipmap_anisotropic;
uniform vec4 albedo_color : source_color = vec4(1.0);
uniform vec3 tint = vec3(1.0);
uniform float tile_atlas = 0.0; // 1: gebackene Kachelbaeume, viertes Feld ist Schilf und Kraut
uniform float atlas_size = 512.0;
uniform float wind_strength : hint_range(0.0, 2.0) = 1.0;
uniform float wind_speed : hint_range(0.0, 3.0) = 1.0;
uniform float cutout : hint_range(0.0, 1.0) = 1.0;
uniform float bark : hint_range(0.0, 1.0) = 0.0;
// Stufenwechsel: +1 nahe Stufe (blendet aus), -1 mittlere (blendet ein), 0 immer sichtbar
uniform float lod_mode : hint_range(-1.0, 1.0) = 0.0;
uniform vec2 lod_range = vec2(40.0, 52.0);

varying vec3 v_world;
varying vec3 v_normal;
varying vec3 v_tone;
varying float v_cam_dist; // waagrecht zur Hauptkamera, auch im Schattendurchgang

// Wie stark sich ein Motiv im Wind bewegt (x: wiegen, y: flattern).
vec2 wind_weight(vec2 uv) {
	if (uv.x < 0.5) {
		if (uv.y < 0.5) {
			return vec2(0.5, 0.4 + 0.6 * clamp((0.5 - uv.y) * 2.0, 0.0, 1.0));
		}
		float t = clamp((1.0 - uv.y) * 2.0, 0.0, 1.0);
		return vec2(t * t, 0.3 * t);
	}
	return uv.y < 0.5 ? vec2(0.5, 0.6) : vec2(0.45, 0.5);
}

void vertex() {
	vec3 wp = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
	v_normal = normalize((MODEL_MATRIX * vec4(NORMAL, 0.0)).xyz);
	float dist = length(CAMERA_POSITION_WORLD - wp);
	float near = 1.0 - smoothstep(50.0, 90.0, dist);
	if (near > 0.0 && cutout > 0.5) {
		vec2 w = wind_weight(UV) * wind_strength;
		float t = TIME * wind_speed;
		float ph = (wp.x * 7.0 + wp.z * 3.0) * (TAU / 256.0);
		float gust = 0.55 + 0.45 * sin(t * 0.31 - ph * 0.25);
		float sway = (sin(t * 1.25 - ph) * 0.7 + sin(t * 2.05 - ph * 2.0) * 0.3) * gust;
		float flutter = sin(t * 5.3 + dot(wp, vec3(2.9, 2.1, 3.7)));
		vec3 d = vec3(0.92, 0.0, 0.38) * (0.045 * w.x * (sway + 0.35 * gust))
			+ vec3(0.6, 0.35, 0.6) * (0.016 * w.y * flutter);
		VERTEX += (d * near) * mat3(MODEL_MATRIX) / max(dot(MODEL_MATRIX[1].xyz, MODEL_MATRIX[1].xyz), 0.0001);
	}
	v_world = wp;
	v_cam_dist = distance(MAIN_CAM_INV_VIEW_MATRIX[3].xz, wp.xz);
	// Kein Baum wie der andere: heller, gelber, dunkler je Standort.
	float a = ts_noise(wp.xz, 8.0);
	float b = ts_noise(wp.xz + vec2(91.0, 37.0), 32.0);
	v_tone = mix(vec3(0.84, 0.88, 0.96), vec3(1.26, 1.13, 0.98), clamp(a * 0.65 + b * 0.35, 0.0, 1.0));
}

void fragment() {
	float gone = 0.0; // Anteil der Blaetter, die beim Stufenwechsel schon weg sind
	if (abs(lod_mode) > 0.5) {
		// Erst kommt die ferne Stufe Blatt fuer Blatt dazu, dann geht die nahe — nie ein Loch, nie ein Raster.
		float f = clamp((v_cam_dist - lod_range.x) / (lod_range.y - lod_range.x), 0.0, 1.0);
		gone = lod_mode > 0.0 ? clamp(f * 2.0 - 1.0, 0.0, 1.0) : clamp(1.0 - f * 2.0, 0.0, 1.0);
		float leaf = bark > 0.5 ? 0.5 : ts_hash21(floor(UV * 36.0) + floor(v_normal.xz * 3.0) * 7.0);
		if (gone > leaf * 0.998 + 0.001) {
			discard;
		}
	}
	vec4 tex = texture(albedo_tex, UV);
	if (bark > 0.5) {
		// Das Rindenbild wird am Stamm auf Meter vergroessert: nur sein Grundton zaehlt,
		// Furchen und Flecken entstehen aus Umfangswinkel und Hoehe.
		int column = int(clamp(UV.x, 0.0, 0.999) * 4.0);
		tex.rgb = vec3(column == 0 ? 0.70 : (column == 1 ? 0.62 : (column == 2 ? 0.90 : 0.82)));
		float turn = atan(v_normal.z, v_normal.x) / TAU + 0.5;
		float up = mod(v_world.y, 256.0);
		float fade = 1.0 - smoothstep(12.0, 45.0, length(CAMERA_POSITION_WORLD - v_world));
		float bend = ts_noise(vec2(turn * 8.0, up * 3.0), 1.0) * 0.9;
		float ridge = abs((ts_noise(vec2(turn * 34.0 + bend, up * 1.3), 1.0) * 0.65 + ts_noise(vec2(turn * 71.0 + bend, up * 4.0), 1.0) * 0.35) * 2.0 - 1.0);
		float fine = ts_noise(vec2(turn * 60.0 + bend, up * 12.0), 1.0);
		float patchy = ts_noise(vec2(turn * 5.0, up * 0.8) + 31.0, 1.0);
		tex.rgb *= mix(1.0, mix(0.66, 1.10, smoothstep(0.0, 0.34, ridge)) * mix(0.88, 1.12, fine), fade) * mix(0.86, 1.12, patchy);
	}
	// Die Vorlagen sind innen fuenfmal dunkler als aussen gefaerbt — auf rund das
	// Doppelte stauchen, den Rest macht der Schatten.
	vec3 vc = COLOR.rgb * clamp(pow(ts_lum(COLOR.rgb) / mix(0.13, 0.20, bark), mix(-0.50, -0.60, bark)), 0.6, 3.0);
	vec3 col = ts_lin(tex.rgb) * ts_lin(albedo_color.rgb) * vc * tint * mix(v_tone, vec3(1.0), bark);
	if (bark < 0.5) {
		// Alle Baumarten auf eine Farbfamilie ziehen: echtes Laub ist oliv (Rot fast wie Gruen,
		// etwas Blau), Nadeln sind dunkler und graugruen, nie tuerkis.
		float l = ts_lum(col);
		float needle = smoothstep(0.42, 0.72, col.b / max(col.g, 0.001));
		vec3 family = mix(vec3(0.86, 1.09, 0.38), vec3(0.76, 1.10, 0.55), needle) * mix(1.0, 0.62, needle);
		vec3 hue = mix(vec3(1.08, 0.98, 0.90), vec3(0.93, 1.02, 1.08), ts_noise(v_world.xz + vec2(13.0, 57.0), 16.0));
		col = mix(col, l * family * hue, 0.72);
		col.r = min(col.r, col.g * 0.90);
	}

	if (tile_atlas > 0.5 && UV.x > 0.5 && UV.y > 0.5) {
		col *= vec3(0.62, 0.66, 0.95); // sonst leuchtet Schilf heller als jede Wiese
	}

	if (cutout > 0.5) {
		// Verkleinerte Mip-Stufen verlieren Deckung: ausgleichen, sonst werden Kronen in der Ferne duenn.
		vec2 px = max(abs(dFdx(UV)), abs(dFdy(UV))) * atlas_size;
		float lod = max(0.0, log2(max(max(px.x, px.y), 0.0001)));
		float a = tex.a * (1.0 + 0.10 * lod);
		// Winter: Laubbaeume behalten nur einzelne braune Blaetter, Nadeln bleiben.
		bool leafy_card = tile_atlas > 0.5 ? (UV.y < 0.5 ? UV.x < 0.5 : UV.x < 0.24) : !(UV.x > 0.5 && UV.y < 0.5);
		if (snow_amount > 0.01 && leafy_card) {
			a *= step(snow_amount * 0.62, ts_hash21(floor(UV * 44.0)));
			col = mix(col, ts_lum(col) * vec3(1.35, 0.95, 0.60), snow_amount * 0.8);
		}
		// Karten von der Kante gesehen sind nur Striche — ausblenden.
		vec3 fn = cross(dFdx(v_world), dFdy(v_world));
		float facing = abs(dot(normalize(fn + vec3(1e-9)), normalize(CAMERA_POSITION_WORLD - v_world)));
		a *= smoothstep(0.08, 0.30, facing);
		a = clamp((a - 0.5) / max(fwidth(a), 0.02) + 0.5, 0.0, 1.0);
#ifdef TS_FRINGE
		// Nur der halbdurchsichtige Saum ausserhalb der opaken Flaeche
		if (a < 0.03 || a >= 0.5) {
			discard;
		}
		ALPHA = a * 1.6;
	}
#else
		if (a < 0.5) {
			discard;
		}
		ALPHA = 1.0;
		// Macht das Material opak: schreibt Tiefe (Spiegelung im Wasser) und muss nicht sortiert werden.
		ALPHA_SCISSOR_THRESHOLD = 0.5;
	} else if (bark < 0.5) {
		// Waldkoerper sind geschlossene Knollen: Blattstruktur aufpraegen und den Umriss ausfransen.
		vec3 q = v_world * 1.0;
		vec2 p1 = q.xz + q.y * vec2(0.73, 0.41);
		vec2 p2 = q.zx * vec2(1.0, -1.0) + q.y * vec2(-0.37, 0.83);
		float dist = length(CAMERA_POSITION_WORLD - v_world);
		float n1 = ts_noise(p1, 1.0) * 0.5 + ts_noise(p2, 0.5) * 0.5;
		float n2 = ts_noise(p1, 0.25) * 0.5 + ts_noise(p2, 0.125) * 0.5;
		float fine = 1.0 - smoothstep(40.0, 140.0, dist);
		float leafy = mix(n1, n1 * 0.45 + n2 * 0.55, fine);
		col *= mix(1.0, 0.45 + 1.10 * leafy, 0.85 * (1.0 - smoothstep(150.0, 500.0, dist)));
		float crowns = ts_noise(v_world.xz + v_world.y * vec2(0.6, 0.3), 8.0) * 0.7 + ts_noise(v_world.xz, 4.0) * 0.3;
		col *= mix(1.0, 0.55 + 0.90 * crowns, smoothstep(40.0, 160.0, dist));
		vec3 fn = normalize(cross(dFdx(v_world), dFdy(v_world)) + vec3(1e-9));
		float edge = abs(dot(fn, normalize(CAMERA_POSITION_WORLD - v_world)));
		// Weit weg bleibt die Kronendecke geschlossen, sonst blitzt der Himmel durch.
		if (dist < 130.0 && leafy > 0.30 + edge * 1.1 + smoothstep(70.0, 130.0, dist)) {
			discard;
		}
	}
#endif

	if (snow_amount > 0.01) {
		// Schnee liegt in Flecken auf den Zweigen; darunter bleibt mattes Wintergruen.
		float clump = ts_noise(v_world.xz + v_world.y * vec2(0.7, 0.4), 0.5) * 0.6 + ts_noise(v_world.xz - v_world.y * vec2(0.3, 0.8), 0.125) * 0.4;
		float cap = smoothstep(0.35, 0.75, clump + v_normal.y * 0.28 - 0.10) * snow_amount;
		col = mix(col, vec3(ts_lum(col)) * vec3(0.95, 1.0, 0.80), 0.55 * snow_amount * (1.0 - bark));
		col = mix(col, vec3(0.52, 0.56, 0.62), cap * mix(0.75, 0.25, bark));
	}

	ALBEDO = ts_srgb(min(col, vec3(0.8)));
	NORMAL = normalize((VIEW_MATRIX * vec4(v_normal, 0.0)).xyz);
	ROUGHNESS = 0.95;
	SPECULAR = 0.0;
}

void light() {
	float ndl = dot(NORMAL, LIGHT);
	if (LIGHT_IS_DIRECTIONAL) {
		// Licht streut in der Krone: weicher Terminator, Schatten nie ganz schwarz,
		// und gegen die Sonne leuchten die Blaetter gelbgruen.
		float soft = mix(0.80, 0.10, bark);
		float wrap = clamp((ndl + soft) / (1.0 + soft), 0.0, 1.0);
		float shade = mix(mix(0.32, 0.22, bark), 1.0, ATTENUATION);
		float through = (pow(max(dot(VIEW, -LIGHT), 0.0), 3.0) * 0.55 + max(-ndl, 0.0) * 0.30) * (1.0 - bark);
		DIFFUSE_LIGHT += LIGHT_COLOR / PI * (wrap * shade + vec3(1.30, 1.20, 0.45) * through * shade);
	} else {
		DIFFUSE_LIGHT += LIGHT_COLOR / PI * (max(ndl, 0.0) * 0.7 + 0.3) * ATTENUATION;
	}
}
