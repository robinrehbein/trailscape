shader_type spatial;
render_mode cull_back, depth_draw_opaque, diffuse_burley, specular_schlick_ggx;

#include "res://shaders/common.gdshaderinc"

uniform sampler2D albedo_tex : source_color, filter_linear_mipmap_anisotropic;
uniform bool has_albedo_tex = false;
uniform vec4 albedo_color : source_color = vec4(1.0);
uniform bool is_roof = false;
uniform bool has_atlas_uv = true;
uniform float night_amount : hint_range(0.0, 1.0) = 0.0;
uniform float snow_amount : hint_range(0.0, 1.0) = 0.0;

varying vec3 v_world_pos;
varying vec3 v_world_normal;

float hash21(vec2 p) {
	p += vec2(17.3, 31.7);
	vec3 p3 = fract(vec3(p.xyx) * 0.1031);
	p3 += dot(p3, p3.yzx + 33.33);
	return fract((p3.x + p3.y) * p3.z);
}

float hash31(vec3 p3) {
	p3 = fract(p3 * 0.1031);
	p3 += dot(p3, p3.zyx + 31.32);
	return fract((p3.x + p3.y) * p3.z);
}

// Periodic value noise wrapping seamlessly on 256 m (floating_origin step)
float periodic_noise(vec2 coord, float inv_cell_m, float period_cells) {
	vec2 p = coord * inv_cell_m;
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

void vertex() {
	v_world_pos = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
	v_world_normal = normalize((MODEL_MATRIX * vec4(NORMAL, 0.0)).xyz);
}

void fragment() {
	// Screen-space derivatives computed in uniform control flow for GLES3 safety
	vec3 dwdx = dFdx(v_world_pos);
	vec3 dwdy = dFdy(v_world_pos);
	vec2 duvdx = dFdx(UV);
	vec2 duvdy = dFdy(UV);

	vec4 tex = has_albedo_tex ? texture(albedo_tex, UV) : vec4(1.0);
	// Vertexfarbe ist linear, hier wird in sRGB gerechnet; Putz bleibt unter Kalkweiss
	vec3 base_col = min(tex.rgb * albedo_color.rgb * ts_srgb(COLOR.rgb), is_roof ? vec3(0.56, 0.55, 0.54) : vec3(0.75, 0.735, 0.70));
	// Putz und Ziegel altern fleckig
	base_col *= 0.92 + 0.14 * periodic_noise(v_world_pos.xz + v_world_pos.y * vec2(0.7, 0.4), 0.5, 128.0);
	vec3 col = base_col;

	vec3 n_geo = normalize(v_world_normal);
	bool is_vertical_wall = (!is_roof) && (abs(n_geo.y) < 0.35);

	vec2 horiz_dir = vec2(n_geo.z, -n_geo.x);
	float horiz_len = length(horiz_dir);
	vec3 wall_right = horiz_len > 1e-4
		? vec3(horiz_dir.x / horiz_len, 0.0, horiz_dir.y / horiz_len)
		: vec3(1.0, 0.0, 0.0);

	// Detect dark cool glass window panes strictly on vertical atlas-textured walls
	float glass_mask = 0.0;
	int band_idx = 0;
	float band_v = 0.0;
	float bay_id = 0.0;
	float bay_u = 0.0;

	if (has_albedo_tex && has_atlas_uv && is_vertical_wall && UV.y >= 0.0 && UV.y < 0.502) {
		float band_f = UV.y * 8.0;
		band_idx = int(floor(band_f)); // 0=plaster, 1=timber, 2=brick, 3=slate
		band_v = fract(band_f);

		float bay_f = UV.x * 4.0;
		bay_id = floor(bay_f);
		bay_u = fract(bay_f);
		int bay_mod = int(floor(mod(bay_id, 4.0) + 0.5));

		float pane_x = 1.0 - smoothstep(0.165, 0.195, abs(bay_u - 0.5));
		float pane_y = smoothstep(0.215, 0.245, band_v) * (1.0 - smoothstep(0.635, 0.665, band_v));
		float uv_pane = pane_x * pane_y;
		// Timber blind bay (bay == 2 in TIMBER_WINDOWS) has diagonal beams and no glass
		if (band_idx == 1 && bay_mod == 2) {
			uv_pane = 0.0;
		}

		if (uv_pane > 0.01) {
			float tex_mx = max(tex.r, max(tex.g, tex.b));
			float tex_mn = min(tex.r, min(tex.g, tex.b));
			float tex_lum = dot(tex.rgb, vec3(0.2126, 0.7152, 0.0722));
			float tex_sat = (tex_mx - tex_mn) / max(tex_mx, 0.004);
			float tex_cool = tex.b - tex.r;

			float is_dark = 1.0 - smoothstep(0.32, 0.48, tex_lum);
			float is_low_sat = 1.0 - smoothstep(0.42, 0.62, tex_sat);
			float is_cool_glass = smoothstep(0.010, 0.042, tex_cool) * smoothstep(-0.005, 0.020, tex.b - tex.g);
			glass_mask = uv_pane * is_dark * is_low_sat * is_cool_glass;
		}
	}

	// Deterministic world-space room lighting (~65% of rooms glow warmly at dusk/night)
	vec3 emit = vec3(0.0);
	if (glass_mask > 0.01 && night_amount > 0.005) {
		vec3 bay_vec = wall_right * 2.75;
		vec3 storey_vec = vec3(0.0, -2.958, 0.0);
		float det = duvdx.x * duvdy.y - duvdx.y * duvdy.x;
		if (abs(det) > 1e-7) {
			vec3 dpos_du = (dwdx * duvdy.y - dwdy * duvdx.y) / det;
			vec3 dpos_dv = (dwdy * duvdx.x - dwdx * duvdy.x) / det;
			vec3 cand_bay = dpos_du * 0.25;
			vec3 cand_storey = dpos_dv * 0.125;
			float bl = length(cand_bay);
			if (bl > 1.5 && bl < 4.5 && cand_storey.y < -1.8 && cand_storey.y > -4.2) {
				bay_vec = cand_bay;
				storey_vec = cand_storey;
			}
		}

		// Reconstruct window center so a single pane never splits across a grid boundary
		vec3 win_world = v_world_pos - (bay_u - 0.5) * bay_vec - (band_v - 0.4408) * storey_vec;
		vec2 cell_xz = mod(floor(win_world.xz / 3.2), 80.0);
		float cell_y = floor(win_world.y / 2.6);
		float bay_hash_id = mod(bay_id, 64.0);

		vec3 room_key = vec3(
			cell_xz.x + bay_hash_id * 17.0 + 19.19,
			cell_y + float(band_idx) * 23.0 + 47.73,
			cell_xz.y + bay_hash_id * 7.0 + 83.41
		);
		float h_lit = hash31(room_key);
		if (h_lit >= 0.35) {
			float h_warm = hash31(room_key + vec3(17.3, 9.7, 31.1));
			float h_bright = hash31(room_key + vec3(43.9, 5.3, 19.7));

			vec3 glow_warm = vec3(1.0, 0.66, 0.26);
			vec3 glow_mid = vec3(1.0, 0.76, 0.38);
			vec3 glow_cool = vec3(1.0, 0.85, 0.56);
			vec3 win_col = h_warm < 0.5
				? mix(glow_warm, glow_mid, h_warm * 2.0)
				: mix(glow_mid, glow_cool, (h_warm - 0.5) * 2.0);

			float bx_n = abs(bay_u - 0.5) / 0.18;
			float by_n = clamp((band_v - 0.22) / 0.44, 0.0, 1.0);
			float interior_grad = (1.0 - 0.18 * bx_n * bx_n) * mix(1.10, 0.84, by_n);
			float room_energy = mix(0.78, 1.24, h_bright) * interior_grad;

			emit = win_col * (room_energy * glass_mask * night_amount);
		}
	}

	// Distance-faded tactile facade & roof micro-detail (sRGB-calibrated zero-mean modulation)
	float cam_dist = length(CAMERA_POSITION_WORLD - v_world_pos);
	float near_w = 1.0 - smoothstep(14.0, 52.0, cam_dist);
	float rough = is_roof ? 0.84 : 0.88;
	vec3 p_vec = vec3(0.0);

	if (near_w > 0.01) {
		if (is_vertical_wall) {
			bool use_xy = abs(n_geo.z) >= abs(n_geo.x);
			vec2 wall_p = use_xy ? v_world_pos.xy : v_world_pos.zy;
			float n1 = periodic_noise(wall_p, 4.0, 64.0);
			float n2 = periodic_noise(wall_p + vec2(3.7, 7.1), 10.0, 80.0);
			float grain = (n1 * 0.6 + n2 * 0.4) - 0.5;

			col *= (1.0 + grain * 0.045 * near_w * (1.0 - glass_mask));
			rough = clamp(0.88 - grain * 0.14 * near_w, 0.72, 0.96);

			float n1x = periodic_noise(wall_p + vec2(0.03, 0.0), 4.0, 64.0) - n1;
			float n1y = periodic_noise(wall_p + vec2(0.0, 0.03), 4.0, 64.0) - n1;
			float n2x = periodic_noise(wall_p + vec2(3.715, 7.1), 10.0, 80.0) - n2;
			float n2y = periodic_noise(wall_p + vec2(3.7, 7.115), 10.0, 80.0) - n2;
			vec2 grad = vec2(n1x * 0.6 + n2x * 0.4, n1y * 0.6 + n2y * 0.4) * (1.6 * near_w * (1.0 - glass_mask));
			p_vec = use_xy ? vec3(-grad.x, -grad.y, 0.0) : vec3(0.0, -grad.y, -grad.x);
		} else {
			vec2 roof_p = v_world_pos.xz;
			float n1 = periodic_noise(roof_p, 4.0, 64.0);
			float n2 = periodic_noise(roof_p + vec2(5.3, 2.9), 8.0, 64.0);
			float grain = (n1 * 0.6 + n2 * 0.4) - 0.5;

			col *= (1.0 + grain * 0.05 * near_w);
			rough = clamp(0.84 - grain * 0.14 * near_w, 0.68, 0.95);

			float n1x = periodic_noise(roof_p + vec2(0.03, 0.0), 4.0, 64.0) - n1;
			float n1z = periodic_noise(roof_p + vec2(0.0, 0.03), 4.0, 64.0) - n1;
			float n2x = periodic_noise(roof_p + vec2(5.315, 2.9), 8.0, 64.0) - n2;
			float n2z = periodic_noise(roof_p + vec2(5.3, 2.915), 8.0, 64.0) - n2;
			vec2 grad = vec2(n1x * 0.6 + n2x * 0.4, n1z * 0.6 + n2z * 0.4) * (1.5 * near_w);
			p_vec = vec3(-grad.x, 0.0, -grad.y);

			// Tactile pantile wave & course overlap relief on Band.PANTILE roofs
			if (is_roof && has_albedo_tex && has_atlas_uv && UV.y > 0.828 && UV.y < 0.952) {
				float tile_u = fract(UV.x * 56.0);
				float tile_v = fract((0.9487 - UV.y) * 103.26);
				float wave_u = cos(tile_u * 6.2831853);
				float step_v = smoothstep(0.0, 0.14, tile_v) - smoothstep(0.14, 0.30, tile_v);
				vec3 eave_dir = wall_right;
				vec3 slope_cross = cross(n_geo, eave_dir);
				float slope_len = length(slope_cross);
				vec3 slope_dir = slope_len > 1e-4 ? (slope_cross / slope_len) : vec3(0.0, 0.0, 1.0);
				p_vec += (eave_dir * wave_u * 0.24 + slope_dir * step_v * 0.28) * near_w;
			}
		}
	}

	float spec = 0.42;
	if (glass_mask > 0.01) {
		rough = mix(rough, 0.18, glass_mask);
		p_vec *= (1.0 - glass_mask);
		spec = mix(0.42, 0.78, glass_mask);
	}

	if (near_w > 0.01) {
		p_vec -= dot(p_vec, n_geo) * n_geo;
		vec3 n_world = normalize(n_geo + p_vec);
		NORMAL = normalize((VIEW_MATRIX * vec4(n_world, 0.0)).xyz);
	}

	if (snow_amount > 0.01 && (is_roof || n_geo.y > 0.40)) {
		float rs = periodic_noise(v_world_pos.xz, 0.25, 64.0);
		float roof_frost = snow_amount * smoothstep(0.30, 0.85, n_geo.y) * (0.50 + 0.50 * rs);
		col = mix(col, vec3(0.84, 0.88, 0.93), roof_frost * 0.72);
		rough = mix(rough, 0.88, roof_frost * 0.5);
	}

	ALBEDO = clamp(col, vec3(0.0), vec3(0.98));
	ROUGHNESS = clamp(rough, 0.14, 0.97);
	METALLIC = 0.0;
	SPECULAR = spec;
	EMISSION = emit;
}
