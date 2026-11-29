shader_type spatial;
render_mode cull_back, depth_draw_opaque, diffuse_burley, specular_schlick_ggx;

uniform vec3 base_color : source_color = vec3(0.35, 0.36, 0.27);
uniform vec3 accent_color : source_color = vec3(0.37, 0.82, 0.77);
uniform vec3 tertiary_color : source_color = vec3(0.70, 0.34, 0.22);
uniform int pattern_type = 0; // 0=solid, 1=terra_camo, 2=racing_stripes, 3=two_tone_fade, 4=carbon_weave, 5=diagonal_block, 6=hi_vis_reflex
uniform float roughness_val : hint_range(0.0, 1.0) = 0.28;
uniform float metallic_val : hint_range(0.0, 1.0) = 0.25;
uniform float clearcoat_val : hint_range(0.0, 1.0) = 0.45;
uniform float pattern_scale : hint_range(0.5, 24.0) = 6.5;
uniform float tron_glow : hint_range(0.0, 1.0) = 0.0;

varying vec3 v_local_pos;

float hash31(vec3 p3) {
	p3 = fract(p3 * 0.1031);
	p3 += dot(p3, p3.zyx + 31.32);
	return fract((p3.x + p3.y) * p3.z);
}

float noise3(vec3 p) {
	vec3 i = floor(p);
	vec3 f = fract(p);
	f = f * f * (3.0 - 2.0 * f);

	float n000 = hash31(i + vec3(0.0, 0.0, 0.0));
	float n100 = hash31(i + vec3(1.0, 0.0, 0.0));
	float n010 = hash31(i + vec3(0.0, 1.0, 0.0));
	float n110 = hash31(i + vec3(1.0, 1.0, 0.0));
	float n001 = hash31(i + vec3(0.0, 0.0, 1.0));
	float n101 = hash31(i + vec3(1.0, 0.0, 1.0));
	float n011 = hash31(i + vec3(0.0, 1.0, 1.0));
	float n111 = hash31(i + vec3(1.0, 1.0, 1.0));

	float nx00 = mix(n000, n100, f.x);
	float nx10 = mix(n010, n110, f.x);
	float nx01 = mix(n001, n101, f.x);
	float nx11 = mix(n011, n111, f.x);

	float nxy0 = mix(nx00, nx10, f.y);
	float nxy1 = mix(nx01, nx11, f.y);

	return mix(nxy0, nxy1, f.z);
}

float fbm3(vec3 p) {
	float v = 0.0;
	float amp = 0.55;
	v += amp * noise3(p);
	p = p * 2.03 + vec3(13.1, 7.7, 5.3);
	amp *= 0.5;
	v += amp * noise3(p);
	p = p * 2.07 + vec3(3.9, 19.4, 11.2);
	amp *= 0.5;
	v += amp * noise3(p);
	return v;
}

void vertex() {
	v_local_pos = VERTEX;
}

void fragment() {
	vec3 col = base_color;
	float rough = roughness_val;
	float metal = metallic_val;
	vec3 emit = vec3(0.0);

	if (pattern_type == 1) {
		// Terra Camo: crisp multi-band organic earth camo (base olive, warm sand, terracotta, charcoal, subtle accent)
		vec3 p = v_local_pos * pattern_scale * vec3(1.15, 1.35, 0.85);
		vec3 q = vec3(
			fbm3(p + vec3(1.7, 9.2, 3.4)),
			fbm3(p + vec3(8.3, 2.8, 5.1)),
			fbm3(p + vec3(4.1, 6.5, 1.9))
		);
		float n1 = fbm3(p + q * 1.45);
		float n2 = fbm3(p * 1.60 - q * 0.90 + vec3(12.4, 3.7, 7.2));

		vec3 sand_col = mix(base_color, vec3(0.78, 0.68, 0.48), 0.72);
		vec3 charcoal_col = base_color * 0.28;

		float m_sand = smoothstep(0.46, 0.495, n1);
		float m_terra = smoothstep(0.53, 0.565, n2);
		float m_dark = smoothstep(0.61, 0.645, n1 * 0.52 + n2 * 0.48);
		float m_acc = smoothstep(0.75, 0.775, n2) * (1.0 - m_dark);

		col = mix(base_color, sand_col, m_sand);
		col = mix(col, tertiary_color, m_terra);
		col = mix(col, charcoal_col, m_dark);
		col = mix(col, accent_color, m_acc * 0.60);
		rough = clamp(roughness_val + (m_dark - m_sand) * 0.06, 0.16, 0.92);
	} else if (pattern_type == 2) {
		// Racing / Pro Stripes: main crisp diagonal/chest band + twin parallel pinstripes
		float axis = v_local_pos.y * 1.55 + v_local_pos.z * 0.92 - 0.56;
		float d_main = abs(axis);
		float main_band = 1.0 - smoothstep(0.068, 0.076, d_main);
		float pin_a = 1.0 - smoothstep(0.010, 0.016, abs(d_main - 0.105));
		float pin_b = 1.0 - smoothstep(0.008, 0.014, abs(d_main - 0.145));
		col = mix(base_color, accent_color, main_band);
		col = mix(col, tertiary_color, clamp(pin_a * 0.85 + pin_b * 0.65, 0.0, 1.0));
	} else if (pattern_type == 3) {
		// Two-tone Fade: pro peloton longitudinal + vertical gradient
		float t = clamp((v_local_pos.z + 0.42) * 0.78 + (0.72 - v_local_pos.y) * 0.44, 0.0, 1.0);
		float fade = smoothstep(0.18, 0.82, t);
		col = mix(base_color, accent_color, fade);
	} else if (pattern_type == 4) {
		// Carbon Weave: 2x2 diagonal twill fiber + crisp team accent pinstripe
		vec2 w_uv = vec2(v_local_pos.z + v_local_pos.y, v_local_pos.x + v_local_pos.y * 0.55) * 145.0;
		vec2 cell = floor(w_uv);
		vec2 f = fract(w_uv);
		float twill = mod(cell.x + cell.y, 4.0);
		float warp = step(2.0, twill);
		float strand = sin(mix(f.x, f.y, warp) * 3.14159265) * 0.5 + 0.5;
		vec3 c_dark = base_color * 0.72;
		vec3 c_sheen = base_color * 1.32 + vec3(0.055);
		col = mix(c_dark, c_sheen, strand * 0.70);
		float pin = 1.0 - smoothstep(0.014, 0.022, abs(v_local_pos.y * 1.45 + v_local_pos.z * 0.88 - 0.56));
		col = mix(col, accent_color, pin);
		rough = clamp(roughness_val + (warp - 0.5) * 0.14, 0.12, 0.85);
	} else if (pattern_type == 5) {
		// Diagonal Block: sharp asymmetric geometric block cut
		float cut = v_local_pos.y * 1.35 + v_local_pos.z * 0.92 + v_local_pos.x * 0.62;
		float blk = smoothstep(0.36, 0.385, cut);
		float div = 1.0 - smoothstep(0.0, 0.020, abs(cut - 0.372));
		col = mix(base_color, accent_color, blk);
		col = mix(col, tertiary_color, div * 0.88);
	} else if (pattern_type == 6) {
		// Hi-Vis Reflex: high-contrast neon chest/shoulder band + retro-reflective silver stripes
		float band = 1.0 - smoothstep(0.072, 0.084, abs(v_local_pos.y - 0.27));
		float r1 = 1.0 - smoothstep(0.011, 0.018, abs(v_local_pos.y - 0.37));
		float r2 = 1.0 - smoothstep(0.011, 0.018, abs(v_local_pos.y - 0.17));
		float reflex = clamp(r1 + r2, 0.0, 1.0);
		col = mix(base_color, accent_color, band);
		col = mix(col, tertiary_color, reflex);
		float ndotv = clamp(dot(normalize(NORMAL), normalize(VIEW)), 0.0, 1.0);
		float retro = pow(1.0 - ndotv, 1.5) * 0.32 + 0.12;
		emit = tertiary_color * reflex * retro;
	}

	col *= COLOR.rgb;
	if (tron_glow > 0.001) {
		vec3 tron = vec3(0.0, 0.94, 1.0);
		col = mix(col, tron, tron_glow);
		emit = max(emit, tron * (2.6 * tron_glow));
	}

	ALBEDO = clamp(col, vec3(0.0), vec3(0.92));
	ROUGHNESS = rough;
	METALLIC = metal;
	CLEARCOAT = clearcoat_val;
	CLEARCOAT_ROUGHNESS = 0.18;
	EMISSION = emit;
}
