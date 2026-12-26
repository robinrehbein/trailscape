// Fluss, Teich, Meer. `water_surface.gdshader` spiegelt die Umgebung aus dem Bild
// (Hoch/Ultra), `water_surface_simple.gdshader` nur den Himmel (Standard).

#include "res://shaders/common.gdshaderinc"

uniform vec4 albedo_color : source_color = vec4(0.15, 0.20, 0.155, 1.0);
uniform vec3 sky_top_color : source_color = vec3(0.16, 0.36, 0.70);
uniform vec3 sky_horizon_color : source_color = vec3(0.74, 0.83, 0.92);
uniform float wetness : hint_range(0.0, 1.0) = 0.0;
uniform float snow_amount : hint_range(0.0, 1.0) = 0.0;
uniform float wave_strength : hint_range(0.0, 2.0) = 1.0;

#ifdef TS_SCREEN_REFLECTIONS
uniform sampler2D screen_tex : hint_screen_texture, repeat_disable, filter_linear;
uniform highp sampler2D depth_tex : hint_depth_texture, repeat_disable, filter_nearest;

// Als Makro und ohne Hilfsfunktion: gl_compatibility deklariert Bildpuffer erst
// NACH den eigenen Funktionen, sie sind nur in fragment() sichtbar.
#define SCENE_Z(uv) (INV_PROJECTION_MATRIX[3][2] / (INV_PROJECTION_MATRIX[2][3] * (textureLod(depth_tex, uv, 0.0).r * 2.0 - 1.0) + INV_PROJECTION_MATRIX[3][3]))

// Das Bild ist schon tonwertkorrigiert (Filmic, Weiss 6, Belichtung `screen_exposure`)
// und sRGB-kodiert: zurueckrechnen, sonst waere die Spiegelung doppelt entwickelt.
uniform float screen_exposure = 0.70;
vec3 undo_tonemap(vec3 c) {
	vec3 y = min(ts_lin(c), vec3(0.98)) * 0.8736 + 0.03333;
	vec3 qa = 0.88 * (1.0 - y);
	vec3 qb = 0.06 - 0.6 * y;
	vec3 qc = 0.002 - 0.06 * y;
	return (-qb + sqrt(max(qb * qb - 4.0 * qa * qc, vec3(0.0)))) / (2.0 * qa) / screen_exposure;
}
#endif

varying vec3 v_world;

// Rauschen mit Ableitung: Wellenneigung einer Schicht (Zellgroesse cell_m, wandert mit move Zellen/s).
vec2 wave(vec2 xz, float cell_m, vec2 move) {
	float period = 256.0 / cell_m;
	vec2 p = xz / cell_m + mod(move * TIME, period);
	vec2 i = floor(p);
	vec2 f = p - i;
	vec2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
	vec2 du = 30.0 * f * f * (f * (f - 2.0) + 1.0);
	vec2 i0 = mod(i, period);
	vec2 i1 = mod(i + 1.0, period);
	float a = ts_hash21(i0);
	float b = ts_hash21(vec2(i1.x, i0.y));
	float c = ts_hash21(vec2(i0.x, i1.y));
	float d = ts_hash21(i1);
	float k = a - b - c + d;
	return vec2((b - a + k * u.y) * du.x, (c - a + k * u.x) * du.y);
}

vec2 rain_rings(vec2 xz, float cell_m, vec2 seed) {
	vec2 p = xz / cell_m;
	vec2 cell = mod(floor(p), 256.0 / cell_m) + seed;
	vec2 rnd = ts_hash22(cell);
	vec2 diff = fract(p) - 0.5 - (rnd - 0.5) * 0.3;
	float d = length(diff);
	float age = fract(TIME * mix(1.0, 1.5, rnd.y) + rnd.x * 7.0);
	float dr = d - age * 0.33;
	float amp = sin(dr * 58.0) * exp(-dr * dr * 420.0) * (1.0 - age) * smoothstep(0.5, 0.36, d);
	return diff / max(d, 0.001) * amp;
}

void vertex() {
	v_world = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
}

void fragment() {
	vec2 xz = mod(v_world.xz, 256.0);
	vec3 to_cam = CAMERA_POSITION_WORLD - v_world;
	float dist = length(to_cam);
	vec3 v = to_cam / dist;

	// Windflecken: glatte und gekraeuselte Bereiche wechseln sich ab wie auf einem echten Fluss.
	float calm = smoothstep(0.30, 0.72, ts_noise(xz + vec2(TIME * 0.12, 0.0), 32.0) * 0.6 + ts_noise(xz, 8.0) * 0.4);
	float amp = mix(0.25, 1.0, calm) * wave_strength;
	// Unter Pixelgroesse mitteln sich Wellen weg — ausblenden, sonst flimmert es.
	float px = dist * 0.0016 / max(v.y, 0.05);
	vec2 slope = wave(xz, 4.0, vec2(0.12, 0.05)) * 0.030 * (1.0 - smoothstep(1.2, 4.0, px));
	slope += wave(xz.yx, 1.0, vec2(0.45, -0.32)).yx * 0.034 * (1.0 - smoothstep(0.3, 1.0, px));
	slope += wave(xz, 0.5, vec2(-0.75, 0.62)) * 0.026 * (1.0 - smoothstep(0.15, 0.5, px));
	slope *= amp;
	if (wetness > 0.05) {
		slope += (rain_rings(xz, 0.5, vec2(17.0)) + rain_rings(xz + 0.21, 0.8, vec2(73.0))) * 0.5
			* wetness * (1.0 - smoothstep(8.0, 22.0, dist));
	}
	vec3 n = normalize(vec3(-slope.x, 1.0, -slope.y));

	vec3 r = reflect(-v, n);
	r.y = abs(r.y) + 0.004;
	r = normalize(r);
	vec3 refl = ts_lin(ts_clear_sky(r, sky_top_color, sky_horizon_color));
	// Wolkenbank grob mitspiegeln, sonst ist das Wasser blauer als der Himmel darueber
	vec2 cp = r.xz / (r.y + 0.35) * 24.0 + 128.0;
	float cloud = smoothstep(0.38, 0.72, ts_noise(cp, 16.0) * 0.65 + ts_noise(cp, 4.0) * 0.35);
	refl = mix(refl, ts_lin(sky_horizon_color) * 1.02, cloud * 0.75);

#ifdef TS_SCREEN_REFLECTIONS
	// Der Strahl folgt nur den groben Wellen: Kraeusel reissen das Spiegelbild in Einzelpixel.
	vec3 rs = reflect(-v, normalize(vec3(-slope.x * 0.45, 1.0, -slope.y * 0.45)));
	rs.y = abs(rs.y) + 0.004;
	rs = normalize(rs);
	vec3 r_view = normalize((VIEW_MATRIX * vec4(rs, 0.0)).xyz);
	// Strahl im Kameraraum verfolgen, bis er hinter etwas Sichtbarem verschwindet
	float t = 0.5;
	float prev = 0.0;
	vec2 huv = vec2(-1.0);
	float side_exit = 0.0;
	vec2 last_uv = SCREEN_UV;
	for (int i = 0; i < 30; i++) {
		vec3 p = VERTEX + r_view * t;
		if (p.z > -0.1) {
			break;
		}
		vec4 c = PROJECTION_MATRIX * vec4(p, 1.0);
		vec2 uv = c.xy / c.w * 0.5 + 0.5;
		if (uv.x < 0.0 || uv.x > 1.0) {
			side_exit = 1.0;
			last_uv = vec2(clamp(uv.x, 0.02, 0.98), clamp(uv.y, 0.62, 0.98)); // tiefer stuende dort Boden statt Ufer
			break;
		}
		if (uv.y < 0.0 || uv.y > 1.0) {
			break;
		}
		float behind = SCENE_Z(uv) - p.z;
		if (behind > 0.0 && behind < 2.0 + t * 0.6) {
			float lo = prev;
			float hi = t;
			huv = uv;
			for (int k = 0; k < 5; k++) {
				float m = (lo + hi) * 0.5;
				vec3 q = VERTEX + r_view * m;
				vec4 cq = PROJECTION_MATRIX * vec4(q, 1.0);
				vec2 uq = cq.xy / cq.w * 0.5 + 0.5;
				if (SCENE_Z(uq) > q.z) {
					hi = m;
					huv = uq;
				} else {
					lo = m;
				}
			}
			break;
		}
		prev = t;
		t = t * 1.20 + 0.22;
	}
	// Was seitlich aus dem Bild faellt, setzt der Bildrand auf dieser Hoehe fort: Baeume
	// bleiben Baeume, Himmel bleibt Himmel, statt einer senkrechten Kante.
	if (side_exit > 0.5) {
		vec3 rim = textureLod(screen_tex, last_uv, 0.0).rgb * 0.5
			+ textureLod(screen_tex, vec2(mix(last_uv.x, 0.5, 0.04), last_uv.y), 0.0).rgb * 0.5;
		refl = mix(refl, undo_tonemap(rim), 0.8 * (1.0 - smoothstep(0.30, 0.65, r.y)));
	}
	if (huv.x >= 0.0) {
		vec2 e = vec2(1.0, smoothstep(0.0, 0.06, huv.y) * smoothstep(0.0, 0.18, 1.0 - huv.y));
		// Ueber fuenf Punkte mitteln: einzelne Fehltreffer flimmern sonst als Pixel.
		vec2 o = 1.5 / VIEWPORT_SIZE;
		vec3 s = textureLod(screen_tex, huv, 0.0).rgb * 2.0;
		s += textureLod(screen_tex, huv + o, 0.0).rgb + textureLod(screen_tex, huv - o, 0.0).rgb;
		s += textureLod(screen_tex, huv + vec2(o.x, -o.y), 0.0).rgb + textureLod(screen_tex, huv - vec2(o.x, -o.y), 0.0).rgb;
		refl = mix(refl, undo_tonemap(s / 6.0), e.x * e.y * (1.0 - 0.7 * smoothstep(0.45, 0.80, r.y)));
	}
	// Treffer und Fehltreffer im 2x2-Block mitteln: keine einzelnen Punkte am Rand der Spiegelung
	vec2 side = vec2(fract(FRAGCOORD.x * 0.5) < 0.5 ? 0.5 : -0.5, fract(FRAGCOORD.y * 0.5) < 0.5 ? 0.5 : -0.5);
	refl = max(refl + dFdx(refl) * side.x + dFdy(refl) * side.y, vec3(0.0));
	float bed = max(0.0, VERTEX.z - SCENE_Z(SCREEN_UV)) * v.y;
	ALPHA = smoothstep(0.0, 0.05, bed);
#endif

	float nv = clamp(dot(n, v), 0.0, 1.0);
	float fresnel = 0.02 + 0.98 * pow(1.0 - nv, 5.0);
	// Weit weg sieht man gekippte Wellenflanken: der Mittelwert spiegelt weniger als ein ebener Spiegel.
	fresnel = min(fresnel, 0.82);

	// Kartenblau taugt nicht als Wasserfarbe: Fluesse sind innen gruenbraun, blau ist nur der Himmel darin.
	vec3 body = ts_lin(albedo_color.rgb);
	if (COLOR.r + COLOR.g + COLOR.b < 2.85) {
		body = mix(body, vec3(min(COLOR.r, COLOR.g), COLOR.g, min(COLOR.b, COLOR.g)), 0.25);
	}
	body = mix(body, vec3(0.022, 0.030, 0.037), snow_amount * 0.8);
	ALBEDO = ts_srgb(body * (1.0 - fresnel));
	EMISSION = ts_srgb(refl * fresnel);
	NORMAL = normalize((VIEW_MATRIX * vec4(n, 0.0)).xyz);
	ROUGHNESS = 0.12;
	SPECULAR = 0.0;
}

void light() {
	if (LIGHT_IS_DIRECTIONAL) {
		DIFFUSE_LIGHT += clamp(dot(NORMAL, LIGHT), 0.0, 1.0) * mix(0.45, 1.0, ATTENUATION) * LIGHT_COLOR / PI;
	} else {
		// Lampen gehen im Wasser unter statt es wie Farbe zu beleuchten
		DIFFUSE_LIGHT += clamp(dot(NORMAL, LIGHT), 0.0, 1.0) * 0.06 * ATTENUATION * LIGHT_COLOR / PI;
	}
	vec3 h = normalize(VIEW + LIGHT);
	float glint = pow(max(dot(NORMAL, h), 0.0), 900.0) * 14.0;
	SPECULAR_LIGHT += LIGHT_COLOR / PI * glint * ATTENUATION;
}
