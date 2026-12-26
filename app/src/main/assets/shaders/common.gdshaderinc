// Gemeinsame Bausteine der Welt-Shader.
//
// WICHTIG — Farbraum: gl_compatibility reicht `source_color`-Texturen und -Farben
// roh (sRGB) durch und erwartet ALBEDO und EMISSION ebenfalls sRGB-kodiert; es
// linearisiert erst nach fragment(). Die Vertexfarben der glTF-Kacheln sind dagegen
// linear. Hier wird deshalb alles linear gerechnet: Eingaben durch ts_lin(),
// ALBEDO/EMISSION durch ts_srgb(). Konstanten in den Shadern sind lineare Albedo.
//
// Alles, was von der Weltposition abhaengt, wiederholt sich nach 256 m: Der
// Nullpunkt der Szene springt in Vielfachen davon (`floating_origin`).

vec3 ts_lin(vec3 c) {
	return mix(pow((c + 0.055) / 1.055, vec3(2.4)), c / 12.92, lessThan(c, vec3(0.04045)));
}

vec3 ts_srgb(vec3 c) {
	c = max(c, vec3(0.0));
	return mix(1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055, c * 12.92, lessThan(c, vec3(0.0031308)));
}

float ts_lum(vec3 c) {
	return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

float ts_hash21(vec2 p) {
	vec3 p3 = fract(vec3(p.xyx) * 0.1031);
	p3 += dot(p3, p3.yzx + 33.33);
	return fract((p3.x + p3.y) * p3.z);
}

vec2 ts_hash22(vec2 p) {
	vec3 p3 = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
	p3 += dot(p3, p3.yzx + 33.33);
	return fract((p3.xx + p3.yz) * p3.zy);
}

// Rauschen 0..1 mit Zellen von `cell_m`; 256 / cell_m muss ganzzahlig sein.
float ts_noise(vec2 xz, float cell_m) {
	float period = 256.0 / cell_m;
	vec2 p = xz / cell_m;
	vec2 i = floor(p);
	vec2 f = p - i;
	f = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
	vec2 i0 = mod(i, period);
	vec2 i1 = mod(i + 1.0, period);
	return mix(
		mix(ts_hash21(i0), ts_hash21(vec2(i1.x, i0.y)), f.x),
		mix(ts_hash21(vec2(i0.x, i1.y)), ts_hash21(i1), f.x),
		f.y);
}

// Luftbilder sind Fotos: Lichter gespreizt, oft blau- oder rosastichig. Hier
// wird daraus eine glaubhafte Albedo (Wiese um 0,07, heller Kalk um 0,25).
vec3 ts_natural_albedo(vec3 c) {
	float l = ts_lum(c);
	c.r = min(c.r, c.g * 1.42 + 0.002);
	// Rotes ist Erde und damit nie rosa: je roter, desto weniger Blau.
	c.b = min(c.b, c.g * mix(0.88, 0.52, smoothstep(0.98, 1.25, c.r / max(c.g, 0.001))) + 0.001);
	float green = smoothstep(0.02, 0.22, (c.g - max(c.r, c.b)) / max(c.g, 0.002));
	// Gras auf Fotos: Blau rund ein Drittel von Gruen, nie Neongelb
	c.b = max(c.b, c.g * 0.27 * green);
	c.b = min(c.b, mix(c.b, c.g * 0.42, green)); // Blaustich im Schatten der Aufnahme
	c.r = clamp(c.r, c.g * 0.60 * green, mix(c.r + 0.001, c.g * 0.74, green) + 0.0001);
	c = mix(vec3(ts_lum(c)), c, mix(0.90, 0.80, green));
	float target = l / (1.0 + mix(2.2, 5.5, green) * l) * mix(0.86, 0.66, green) + 0.006;
	return c * (target / max(ts_lum(c), 0.0005));
}

// Wolkenloser Himmel in Blickrichtung (sRGB wie im Himmelsshader) — fuer Himmel und Wasser gleich.
vec3 ts_clear_sky(vec3 dir, vec3 top, vec3 horizon) {
	float y = clamp(dir.y, 0.0, 1.0);
	vec3 mid = mix(horizon, top, 0.55);
	vec3 c = mix(horizon, mid, smoothstep(0.0, 0.20, y));
	return mix(c, top, smoothstep(0.08, 0.85, y));
}
