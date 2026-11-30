shader_type spatial;
render_mode cull_back, depth_draw_opaque, diffuse_burley, specular_schlick_ggx;

uniform sampler2D albedo_tex : source_color, filter_linear_mipmap_anisotropic;
uniform bool has_albedo_tex = false;
uniform vec4 albedo_color : source_color = vec4(1.0);

uniform sampler2D meadow_albedo : source_color, filter_linear_mipmap_anisotropic, repeat_enable;
uniform sampler2D meadow_normal : hint_normal, filter_linear_mipmap_anisotropic, repeat_enable;
uniform sampler2D field_albedo : source_color, filter_linear_mipmap_anisotropic, repeat_enable;
uniform sampler2D field_normal : hint_normal, filter_linear_mipmap_anisotropic, repeat_enable;
uniform sampler2D forest_albedo : source_color, filter_linear_mipmap_anisotropic, repeat_enable;
uniform sampler2D forest_normal : hint_normal, filter_linear_mipmap_anisotropic, repeat_enable;
uniform sampler2D rock_albedo : source_color, filter_linear_mipmap_anisotropic, repeat_enable;
uniform sampler2D rock_normal : hint_normal, filter_linear_mipmap_anisotropic, repeat_enable;

uniform float wetness : hint_range(0.0, 1.0) = 0.0;
uniform float snow_amount : hint_range(0.0, 1.0) = 0.0;
uniform float detail_fade_start : hint_range(20.0, 200.0) = 65.0;
uniform float detail_fade_end : hint_range(60.0, 360.0) = 165.0;
uniform float normal_fade_end : hint_range(40.0, 260.0) = 125.0;

varying vec3 v_world_pos;
varying vec3 v_world_normal;

// Calibrated mean sRGB luminance of each generated 512x512 detail texture (gl_compatibility renders in sRGB)
const float FIELD_MEAN_LUM = 0.392;
const float MEADOW_MEAN_LUM = 0.349;
const float FOREST_MEAN_LUM = 0.262;
const float ROCK_MEAN_LUM = 0.523;

float hash21(vec2 p) {
	p = fract(p * vec2(123.34, 456.21));
	p += dot(p, p + 45.32);
	return fract(p.x * p.y);
}

vec2 hash22(vec2 p) {
	vec3 p3 = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
	p3 += dot(p3, p3.yzx + 33.33);
	return fract((p3.xx + p3.yz) * p3.zy);
}

// Periodic value noise wrapping seamlessly on 256 m (floating_origin step)
float periodic_noise(vec2 xz, float cell_m, float period_cells) {
	vec2 p = xz / cell_m;
	vec2 i = floor(p);
	vec2 f = fract(p);
	f = f * f * (3.0 - 2.0 * f);
	vec2 i0 = mod(i, period_cells);
	vec2 i1 = mod(i + 1.0, period_cells);
	float a = hash21(i0);
	float b = hash21(vec2(i1.x, i0.y));
	float c = hash21(vec2(i0.x, i1.y));
	float d = hash21(i1);
	return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

// 4x4 agricultural field parcels across 256 m (avg ~64 m parcel size)
void field_parcel(vec2 xz, out float out_id, out float out_edge_m) {
	const float CELL_M = 64.0;
	const float PERIOD_CELLS = 4.0;
	vec2 p = xz / CELL_M;
	vec2 ip = floor(p);
	float d1 = 1e6;
	float d2 = 1e6;
	vec2 p1 = vec2(0.0);
	vec2 p2 = vec2(0.0);
	float best_id = 0.0;
	for (int dy = -1; dy <= 1; dy++) {
		for (int dx = -1; dx <= 1; dx++) {
			vec2 nb = ip + vec2(float(dx), float(dy));
			vec2 wnb = mod(floor(nb + 0.5), PERIOD_CELLS);
			vec2 j = hash22(wnb);
			vec2 center = nb + 0.15 + 0.70 * j;
			vec2 diff = p - center;
			float d = dot(diff, diff);
			if (d < d1) {
				d2 = d1;
				p2 = p1;
				d1 = d;
				p1 = center;
				best_id = hash21(wnb + vec2(19.3, 7.7));
			} else if (d < d2) {
				d2 = d;
				p2 = center;
			}
		}
	}
	float sep = length(p2 - p1);
	out_id = best_id;
	out_edge_m = sep > 1e-4 ? ((d2 - d1) / (2.0 * sep)) * CELL_M : CELL_M;
}

// Dual-scale anti-tiling XZ sample using Pythagorean rotation (4/5, 3/5) -> exact integer repeats per 256 m
void sample_dual_xz(
	sampler2D alb_tex,
	sampler2D nrm_tex,
	vec2 xz,
	vec2 dpdx,
	vec2 dpdy,
	float rep1,
	float rep2,
	float macro_blend,
	out vec3 out_alb,
	out vec2 out_nxz
) {
	float s1 = rep1 / 256.0;
	vec2 uv1 = xz * s1;
	vec3 c1 = textureGrad(alb_tex, uv1, dpdx * s1, dpdy * s1).rgb;
	vec2 n1_raw = textureGrad(nrm_tex, uv1, dpdx * s1, dpdy * s1).rg * 2.0 - 1.0;
	vec2 n1 = vec2(n1_raw.x, -n1_raw.y);

	// 36.87 deg Pythagorean rotation: (0.8, -0.6; 0.6, 0.8) * 5 * k / 256 -> integer shift per 256 m
	float s2 = rep2 / 256.0;
	const float CA = 0.8;
	const float SA = 0.6;
	vec2 uv2 = vec2(CA * xz.x - SA * xz.y, SA * xz.x + CA * xz.y) * s2;
	vec2 dx2 = vec2(CA * dpdx.x - SA * dpdx.y, SA * dpdx.x + CA * dpdx.y) * s2;
	vec2 dy2 = vec2(CA * dpdy.x - SA * dpdy.y, SA * dpdy.x + CA * dpdy.y) * s2;
	vec3 c2 = textureGrad(alb_tex, uv2, dx2, dy2).rgb;
	vec2 n2_raw = textureGrad(nrm_tex, uv2, dx2, dy2).rg * 2.0 - 1.0;
	vec2 n2_uv = vec2(n2_raw.x, -n2_raw.y);
	vec2 n2 = vec2(CA * n2_uv.x + SA * n2_uv.y, -SA * n2_uv.x + CA * n2_uv.y);

	out_alb = mix(c1, c2, macro_blend);
	out_nxz = mix(n1, n2, macro_blend * 0.72);
}

// 6 Pythagorean rotated parcel orientations whose scaled matrices map 256 m shifts to exact integers
void parcel_basis(float pid, out float ca, out float sa, out float scale) {
	int idx = int(floor(pid * 6.0));
	if (idx == 0) {
		ca = 0.96; sa = 0.28; scale = 50.0 / 256.0;         // (24,7)/25 * 50/256 -> (48,14)
	} else if (idx == 1) {
		ca = 0.80; sa = 0.60; scale = 55.0 / 256.0;         // (4,3)/5 * 55/256 -> (44,33)
	} else if (idx == 2) {
		ca = 0.60; sa = 0.80; scale = 50.0 / 256.0;         // (3,4)/5 * 50/256 -> (30,40)
	} else if (idx == 3) {
		ca = 0.28; sa = 0.96; scale = 50.0 / 256.0;         // (7,24)/25 * 50/256 -> (14,48)
	} else if (idx == 4) {
		ca = -0.38461538; sa = 0.92307692; scale = 52.0 / 256.0; // (-5,12)/13 * 52/256 -> (-20,48)
	} else {
		ca = -0.88235294; sa = 0.47058824; scale = 51.0 / 256.0; // (-15,8)/17 * 51/256 -> (-45,24)
	}
}

void vertex() {
	v_world_pos = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
	v_world_normal = normalize((MODEL_MATRIX * vec4(NORMAL, 0.0)).xyz);
}

void fragment() {
	// Screen-space world derivatives computed before any branch for clean GLES3 mipmapping
	vec3 dwdx = dFdx(v_world_pos);
	vec3 dwdy = dFdy(v_world_pos);
	vec2 dpdx = dwdx.xz;
	vec2 dpdy = dwdy.xz;

	vec3 base_col = albedo_color.rgb * COLOR.rgb;
	if (has_albedo_tex) {
		base_col *= texture(albedo_tex, UV).rgb;
	}

	vec3 n_geo = normalize(v_world_normal);
	float cam_dist = length(CAMERA_POSITION_WORLD - v_world_pos);
	float detail_w = 1.0 - smoothstep(detail_fade_start, detail_fade_end, cam_dist);
	float normal_w = 1.0 - smoothstep(detail_fade_start * 0.72, normal_fade_end, cam_dist);

	// Classify landcover smoothly from base color (aerial / groundTexture / vertex color) + terrain slope
	float mx = max(base_col.r, max(base_col.g, base_col.b));
	float mn = min(base_col.r, min(base_col.g, base_col.b));
	float inv = 1.0 / max(mx, 0.004);
	float lum = dot(base_col, vec3(0.2126, 0.7152, 0.0722));
	float sat = (mx - mn) * inv;
	float greenness = (base_col.g - max(base_col.r, base_col.b)) * inv;
	float warm_brown = (base_col.r - base_col.b) * inv;
	float red_vs_green = (base_col.r - base_col.g) * inv;

	float abs_ny = clamp(abs(n_geo.y), 0.0, 1.0);
	float steep = smoothstep(0.88, 0.65, abs_ny);

	float w_rock = max(steep, smoothstep(0.24, 0.06, sat) * smoothstep(0.20, 0.36, lum) * 0.92);
	float flat_mask = 1.0 - smoothstep(0.55, 0.92, steep);

	float w_field = smoothstep(0.04, 0.28, warm_brown) * smoothstep(-0.02, 0.07, red_vs_green) * flat_mask;
	float w_meadow = smoothstep(-0.04, 0.12, greenness) * smoothstep(0.12, 0.24, lum) * (1.0 - 0.85 * w_field) * flat_mask;
	float w_forest = smoothstep(0.34, 0.18, lum) * (1.0 - 0.55 * w_field) * (1.0 - 0.65 * steep) * flat_mask;
	// Cool dark blue-green forest canopy shadows in aerial orthophotos also lean toward forest floor
	float cool_dark = smoothstep(0.0, 0.20, (base_col.b - base_col.r) * inv) * smoothstep(0.34, 0.16, lum) * flat_mask;
	w_forest = max(w_forest, cool_dark * 0.85);

	vec4 wts = vec4(w_meadow, w_field, w_forest, w_rock) + vec4(0.005, 0.0, 0.0, 0.0);
	wts /= (wts.x + wts.y + wts.z + wts.w);

	vec3 col = base_col;
	float rough = 0.88;
	vec3 n_perturb = vec3(0.0);

	if (detail_w > 0.005) {
		float m_low = periodic_noise(v_world_pos.xz, 16.0, 16.0);
		float m_mid = periodic_noise(v_world_pos.xz + vec2(37.0, 91.0), 8.0, 32.0);
		float macro_blend = clamp(0.20 + 0.44 * (m_low * 0.65 + m_mid * 0.35), 0.14, 0.64);
		float macro_tint = 0.88 + 0.24 * (m_low * 0.6 + m_mid * 0.4);

		vec3 det_col = vec3(0.0);
		float det_rough = 0.0;

		// 1. Meadow / Grass (3.2 m primary + 7.31 m rotated anti-tiling)
		if (wts.x > 0.02) {
			vec3 m_alb;
			vec2 m_nxz;
			sample_dual_xz(meadow_albedo, meadow_normal, v_world_pos.xz, dpdx, dpdy, 80.0, 35.0, macro_blend, m_alb, m_nxz);
			float t_lum = dot(m_alb, vec3(0.2126, 0.7152, 0.0722));
			float rel = clamp(t_lum / MEADOW_MEAN_LUM, 0.62, 1.32);
			vec3 relit = m_alb * clamp(max(lum, 0.14) / MEADOW_MEAN_LUM, 0.55, 1.30);
			vec3 m_col = mix(base_col * rel, relit, 0.52) * macro_tint;
			det_col += m_col * wts.x;
			det_rough += 0.87 * wts.x;
			n_perturb += vec3(m_nxz.x, 0.0, m_nxz.y) * (0.58 * wts.x);
		}

		// 2. Farmland / Field (per-parcel Voronoi orientation + grassy headland border)
		if (wts.y > 0.02) {
			float pid;
			float edge_m;
			field_parcel(v_world_pos.xz, pid, edge_m);

			float ca;
			float sa;
			float f_scale;
			parcel_basis(pid, ca, sa, f_scale);

			vec2 f_xz = vec2(ca * v_world_pos.x - sa * v_world_pos.z, sa * v_world_pos.x + ca * v_world_pos.z) * f_scale;
			vec2 f_dx = vec2(ca * dpdx.x - sa * dpdx.y, sa * dpdx.x + ca * dpdx.y) * f_scale;
			vec2 f_dy = vec2(ca * dpdy.x - sa * dpdy.y, sa * dpdy.x + ca * dpdy.y) * f_scale;

			vec3 f_alb = textureGrad(field_albedo, f_xz, f_dx, f_dy).rgb;
			vec2 f_nraw = textureGrad(field_normal, f_xz, f_dx, f_dy).rg * 2.0 - 1.0;
			vec2 f_nuv = vec2(f_nraw.x, -f_nraw.y);
			vec2 f_nxz = vec2(ca * f_nuv.x + sa * f_nuv.y, -sa * f_nuv.x + ca * f_nuv.y);

			float tilth = periodic_noise(v_world_pos.xz + vec2(pid * 47.0, pid * 83.0), 8.0, 32.0);
			float parcel_tone = mix(0.86, 1.14, fract(pid * 13.37));
			float headland = 1.0 - smoothstep(0.3, 1.8, edge_m);

			float t_lum = dot(f_alb, vec3(0.2126, 0.7152, 0.0722));
			float rel = clamp(t_lum / FIELD_MEAN_LUM, 0.60, 1.32);
			vec3 relit = f_alb * clamp(max(lum, 0.16) / FIELD_MEAN_LUM, 0.55, 1.30);
			vec3 f_col = mix(base_col * rel, relit, 0.58) * parcel_tone * (0.90 + 0.18 * tilth);

			// Narrow grassy headland strip between parcels
			f_col = mix(f_col, base_col * (0.92 + 0.16 * tilth), headland * 0.55);
			f_nxz *= (1.0 - headland * 0.65);

			det_col += f_col * wts.y;
			det_rough += mix(0.93, 0.86, tilth * 0.4) * wts.y;
			n_perturb += vec3(f_nxz.x, 0.0, f_nxz.y) * (0.85 * wts.y);
		}

		// 3. Forest Floor (2.56 m primary + 5.69 m rotated anti-tiling)
		if (wts.z > 0.02) {
			vec3 fo_alb;
			vec2 fo_nxz;
			sample_dual_xz(forest_albedo, forest_normal, v_world_pos.xz, dpdx, dpdy, 100.0, 45.0, macro_blend, fo_alb, fo_nxz);
			float t_lum = dot(fo_alb, vec3(0.2126, 0.7152, 0.0722));
			float rel = clamp(t_lum / FOREST_MEAN_LUM, 0.62, 1.32);
			float eff_lum = max(lum, 0.16);
			vec3 relit = fo_alb * clamp(eff_lum / FOREST_MEAN_LUM, 0.55, 1.25);
			vec3 fo_col = mix(base_col * rel, relit, 0.58) * macro_tint;
			det_col += fo_col * wts.z;
			det_rough += 0.91 * wts.z;
			n_perturb += vec3(fo_nxz.x, 0.0, fo_nxz.y) * (0.72 * wts.z);
		}

		// 4. Alpine Rock / Steep Slope (smoothly blended XZ + cliff-wall strata)
		if (wts.w > 0.02) {
			vec3 r_alb_xz;
			vec2 r_nxz;
			sample_dual_xz(rock_albedo, rock_normal, v_world_pos.xz, dpdx, dpdy, 40.0, 20.0, macro_blend, r_alb_xz, r_nxz);
			vec3 r_n_world = vec3(r_nxz.x, 0.0, r_nxz.y);
			vec3 r_alb = r_alb_xz;

			float wall_w = smoothstep(0.88, 0.56, abs_ny);
			if (wall_w > 0.02) {
				const float CLIFF_S = 40.0 / 256.0;
				float ax = abs(n_geo.x);
				float az = abs(n_geo.z);
				float xy_w = smoothstep(0.32, 0.68, az / max(ax + az, 0.001));

				vec3 c_alb = vec3(0.0);
				vec3 c_npert = vec3(0.0);
				if (xy_w > 0.02) {
					vec2 uv_xy = vec2(v_world_pos.x, -v_world_pos.y) * CLIFF_S;
					vec2 dx_xy = vec2(dwdx.x, -dwdx.y) * CLIFF_S;
					vec2 dy_xy = vec2(dwdy.x, -dwdy.y) * CLIFF_S;
					vec3 a_xy = textureGrad(rock_albedo, uv_xy, dx_xy, dy_xy).rgb;
					vec2 n_xy = textureGrad(rock_normal, uv_xy, dx_xy, dy_xy).rg * 2.0 - 1.0;
					c_alb += a_xy * xy_w;
					c_npert += vec3(n_xy.x, n_xy.y, 0.0) * xy_w;
				}
				if (xy_w < 0.98) {
					float zy_w = 1.0 - xy_w;
					vec2 uv_zy = vec2(v_world_pos.z, -v_world_pos.y) * CLIFF_S;
					vec2 dx_zy = vec2(dwdx.z, -dwdx.y) * CLIFF_S;
					vec2 dy_zy = vec2(dwdy.z, -dwdy.y) * CLIFF_S;
					vec3 a_zy = textureGrad(rock_albedo, uv_zy, dx_zy, dy_zy).rgb;
					vec2 n_zy = textureGrad(rock_normal, uv_zy, dx_zy, dy_zy).rg * 2.0 - 1.0;
					c_alb += a_zy * zy_w;
					c_npert += vec3(0.0, n_zy.y, n_zy.x) * zy_w;
				}

				r_alb = mix(r_alb_xz, c_alb, wall_w);
				r_n_world = mix(r_n_world, c_npert, wall_w);
			}

			float t_lum = dot(r_alb, vec3(0.2126, 0.7152, 0.0722));
			float rel = clamp(t_lum / ROCK_MEAN_LUM, 0.60, 1.32);
			float eff_lum = clamp(lum, 0.28, 0.62);
			vec3 relit = r_alb * clamp(eff_lum / ROCK_MEAN_LUM, 0.55, 1.25);
			float rock_blend = mix(0.62, 0.84, wall_w);
			vec3 r_col = mix(base_col * rel, relit, rock_blend) * (0.92 + 0.14 * m_low);

			det_col += r_col * wts.w;
			det_rough += 0.78 * wts.w;
			n_perturb += r_n_world * (0.95 * wts.w);
		}

		col = mix(base_col, det_col, detail_w);
		rough = mix(0.90, det_rough, detail_w);
	}

	// Project perturbed micro-normals onto terrain surface & transform to view space
	if (normal_w > 0.005) {
		vec3 p_vec = n_perturb * normal_w;
		p_vec -= dot(p_vec, n_geo) * n_geo;
		vec3 n_world = normalize(n_geo + p_vec);
		NORMAL = normalize((VIEW_MATRIX * vec4(n_world, 0.0)).xyz);
	}

	// Rain wetness: darker damp soil/grass + subtle wet sheen on rock & damp patches
	if (wetness > 0.01) {
		float p1 = periodic_noise(v_world_pos.xz, 8.0, 32.0);
		float p2 = periodic_noise(v_world_pos.xz + vec2(19.0, 43.0), 4.0, 64.0);
		float damp_patch = smoothstep(0.42, 0.78, p1 * 0.65 + p2 * 0.35);
		float absorb = mix(0.66, 0.56, wts.y * 0.7 + wts.z * 0.5);
		col *= mix(1.0, absorb, wetness * (0.70 + 0.30 * damp_patch));
		float wet_rough = mix(0.46, 0.20, damp_patch * (0.45 + 0.55 * wts.w));
		rough = mix(rough, wet_rough, wetness * 0.85);
		SPECULAR = mix(0.38, 0.76, wetness);
	} else {
		SPECULAR = mix(0.32, 0.52, wts.w);
	}

	// Subtle winter frost & snow dusting on flatter terrain
	if (snow_amount > 0.01) {
		float sn1 = periodic_noise(v_world_pos.xz, 8.0, 32.0);
		float sn2 = periodic_noise(v_world_pos.xz + vec2(13.0, 29.0), 4.0, 64.0);
		float slope_keep = smoothstep(0.48, 0.86, n_geo.y);
		float snow_patch = smoothstep(0.24, 0.78, sn1 * 0.65 + sn2 * 0.35);
		float frost = snow_amount * slope_keep * (0.45 + 0.55 * snow_patch);
		col = mix(col, vec3(0.82, 0.86, 0.91), frost * 0.74);
		rough = mix(rough, 0.88, frost * 0.55);
	}

	ALBEDO = clamp(col, vec3(0.0), vec3(0.92));
	ROUGHNESS = clamp(rough, 0.16, 0.96);
	METALLIC = 0.0;
}
