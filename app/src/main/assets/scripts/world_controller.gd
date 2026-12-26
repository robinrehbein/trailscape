extends Node3D
## Trailscape Godot 4 Indoor World Controller
## High-detail 3D cycling world:
## - Real glTF 2.0 cyclist & road bike models (rider.glb, rider_lod.glb, ghost.glb)
##   with Garage 14-zone coloring, synchronized pedal/wheel animations, and standing-climb posture.
## - 3D Handlebar Cockpit with live bike computer display in HANDLEBAR camera mode.
## - Wind-animated foliage shader, procedural near-road micro-grain shader, reflective water,
##   cloud sky shader, circling 3D bird flock, and instanced 3D trees from trees.glb.
## - Slope-following chase camera, auto-detected KOM & Sprint 3D arches, RoboPacer peloton & GPU particles.

@onready var world_env: WorldEnvironment = $WorldEnvironment
@onready var sun_light: DirectionalLight3D = $SunLight
@onready var camera: Camera3D = $Camera3D
@onready var world_root: Node3D = $WorldRoot
@onready var player_rig: Node3D = $PlayerRig
@onready var ghost_rig: Node3D = $GhostRig
@onready var pacer_rig: Node3D = $PacerRig
@onready var pack_root: Node3D = $PackRoot
@onready var arch_root: Node3D = $ArchRoot

var bridge: Object = null
var world_dir: String = ""
var track_step_m: float = 5.0
var track_length_m: float = 0.0
var track_loop: bool = false
var track_e: PackedFloat32Array = PackedFloat32Array()
var track_n: PackedFloat32Array = PackedFloat32Array()
var track_u: PackedFloat32Array = PackedFloat32Array()
var tiles_meta: Array = []
var loaded_tiles: Dictionary = {} # tile_id -> Node3D
var floating_origin: Vector3 = Vector3.ZERO

var camera_mode: String = "CHASE"
var cam_eye: Vector3 = Vector3(0.0, 2.0, 4.5)
var cam_target: Vector3 = Vector3.ZERO
var cam_snapped: bool = true

var rider_dist: float = 0.0
var rider_speed: float = 0.0
var rider_cadence: float = 0.0
var standing_blend: float = 0.0
var aero_blend: float = 0.0
var smoothed_rider_roll: float = 0.0
var anim_time: float = 0.0

var player_actor: Dictionary = {}
var ghost_actor: Dictionary = {}
var pacer_actor: Dictionary = {}
var pack_actors: Array = []
var pack_labels: Array = []
const PACK_RIDER_NAMES: Array = ["Lukas", "Maren", "Tobi", "Nora", "Jan"]
var pending_avatar_colors: Dictionary = {}
var pending_avatar_payload: Dictionary = {}
var gear_attachments_root: Node3D = null
var gear_nodes: Dictionary = {}
var gear_helmet_mat: StandardMaterial3D = null
var gear_bottle_cap_mat: StandardMaterial3D = null
var gear_bag_trim_mat: StandardMaterial3D = null
var gear_radar_led_mat: StandardMaterial3D = null
var gear_radar_active: bool = false

var cockpit_root: Node3D = null
var cockpit_label: Label3D = null
var cockpit_line3_label: Label3D = null
var cockpit_zone_mat: StandardMaterial3D = null
var route_arches: Array = [] # Array of { "dist": float, "label": String }
var animated_flags: Array = [] # Array of { "node": Node3D, "phase": float }
const GATE_WINDOW_AHEAD_M: float = 750.0
const GATE_WINDOW_BEHIND_M: float = 180.0
const KM_WINDOW_AHEAD_M: float = 3000.0
const KM_WINDOW_BEHIND_M: float = 200.0
const KM_POOL_SIZE: int = 6

var segments_received: bool = false
var route_segments: Array = [] # Array of { "id": String, "kind": String, "startDistM": float, "endDistM": float, "label": String }
var gate_specs: Array = [] # Array of { "key": String, "seg_id": String, "kind": String, "role": String, "dist": float, "label": String }
var active_segment_gates: Dictionary = {} # gate_key -> Node3D
var last_gate_update_dist: float = -1000000.0
var gates_dirty: bool = false
var prev_rider_dist: float = 0.0
var has_prev_rider_dist: bool = false
var segment_confetti_times: Dictionary = {} # seg_id -> float anim_time
var segment_confetti_particles: CPUParticles3D = null

var km_marker_root: Node3D = null
var km_marker_pool: Array = [] # Array of { "node": Node3D, "label": Label3D }
var last_km_update_dist: float = -1000000.0
var km_markers_dirty: bool = false

var bird_root: Node3D = null
var birds: Array = [] # Array of { "node": Node3D, "wing_l": Node3D, "wing_r": Node3D, "radius": float, "alt": float, "speed": float, "phase": float }

var player_label: Label3D = null
var pacer_label: Label3D = null
var ghost_label: Label3D = null
var pacer_beacon: Node3D = null

var draft_particles: GPUParticles3D = null
var confetti_particles: GPUParticles3D = null
var rideon_particles: GPUParticles3D = null
var powerup_particles: GPUParticles3D = null
var powerup_mat: StandardMaterial3D = null
var active_powerup_kind: String = "NONE"
var latest_power_w: int = 0
var latest_ftp_w: float = 220.0
var rain_particles: GPUParticles3D = null
var gravel_particles: GPUParticles3D = null
var gravel_mat: StandardMaterial3D = null
var snow_particles: CPUParticles3D = null
var headlight: SpotLight3D = null
var taillight: OmniLight3D = null
var bike_light_nodes: Array = [] # LED lenses & lights toggled at dusk/night/rain
var bike_light_mats: Array = [] # Array of { "mat": StandardMaterial3D, "peak": float }

const DYNAMIC_SKY_CYCLE_S: float = 600.0
const DYNAMIC_SKY_INITIAL_PHASE: float = 0.15
const DYNAMIC_SKY_UPDATE_INTERVAL_S: float = 0.2

var tron_enabled: bool = false
var rain_enabled: bool = false
var gravel_enabled: bool = false
var snow_enabled: bool = false
var graphics_particles_enabled: bool = true
var sky_mode: String = "DAY"
var dynamic_sky_phase: float = DYNAMIC_SKY_INITIAL_PHASE
var dynamic_sky_accum: float = 0.0
var current_hour: float = 15.5
var current_haze: float = 0.25
var current_wetness: float = 0.0
var current_snow_amount: float = 0.0
var current_sky_top: Color = Color(0.16, 0.36, 0.70)
var current_sky_horizon: Color = Color(0.74, 0.83, 0.92)
var current_building_night: float = 0.0
var current_night_factor: float = 0.0
var foliage_materials: Array = []
var matte_materials: Array = []
var matte_shader: Shader = null
var foliage_fringe_shader: Shader = null
var matte_blend_shader: Shader = null
var foliage_atlases: Dictionary = {}
var tree_library_mats: Dictionary = {}
var tree_meshes_mid: Dictionary = {}
var road_materials: Array = []
var terrain_materials: Array = []
var water_materials: Array = []
var building_materials: Array = []
var last_stats_ms: int = 0
var frame_count: int = 0

var foliage_shader: Shader = null
var road_shader: Shader = null
var terrain_shader: Shader = null
var verge_fade_shader: Shader = null
var water_shader: Shader = null
var water_simple_shader: Shader = null
var building_shader: Shader = null
var grass_shader: Shader = null
var ghost_shader: Shader = null
var gear_livery_shader: Shader = null
var grass_tuft_mesh: ArrayMesh = null
var grass_material: ShaderMaterial = null
var vegetation_quality: int = 0 # 0 = STANDARD (disabled), 1 = HIGH (~60%), 2 = ULTRA (100%)
var vegetation_nodes: Array = [] # Array of { "mmi": MultiMeshInstance3D, "high_count": int, "full_count": int }
var track_surfaces: Array = []
var track_seg_grid: Dictionary = {} # Vector2i -> Array of int segment indices
var terrain_textures: Dictionary = {} # key -> ImageTexture
var fallback_white_tex: ImageTexture = null
var tree_meshes: Dictionary = {} # "beech_0" -> Mesh

var garage_mode: bool = false
var garage_orbit_deg: float = 28.0
var garage_target_orbit_deg: float = 28.0
var garage_offset_x: float = 0.0
var garage_target_offset_x: float = 0.0
var garage_offset_y: float = 0.0
var garage_target_offset_y: float = 0.0
var garage_dark_theme: bool = false
var garage_snapped: bool = true
var garage_frames_rendered: int = 0
var garage_ready_notified: bool = false
var garage_saved_tron: bool = false
var garage_saved_state: Dictionary = {}
var garage_studio_root: Node3D = null
var garage_pedestal_mat: StandardMaterial3D = null
var garage_rim_mat: StandardMaterial3D = null
var garage_base_mat: StandardMaterial3D = null
var garage_key_light: DirectionalLight3D = null
var garage_fill_light: DirectionalLight3D = null
var garage_rim_light: DirectionalLight3D = null

const STREETLIGHT_POOL_SIZE: int = 6
const STREETLIGHT_MAX_DIST_M: float = 115.0
const STREETLIGHT_FADE_START_M: float = 80.0
const STREETLIGHT_PEAK_ENERGY: float = 5.2
const STREETLIGHT_OMNI_RANGE: float = 19.0

var streetlight_root: Node3D = null
var streetlight_pool: Array = [] # Array of OmniLight3D (max STREETLIGHT_POOL_SIZE)
var streetlight_head_mat: StandardMaterial3D = null
var streetlight_head_mesh: SphereMesh = null
var streetlight_pole_mat: StandardMaterial3D = null
var streetlight_pole_mesh: CylinderMesh = null
var streetlight_tile_lamps: Dictionary = {} # tile_id -> Array of Vector3 (world_root space)
var streetlight_all_lamps: PackedVector3Array = PackedVector3Array()
var streetlight_dirty: bool = false
var streetlight_lights_enabled: bool = false # false for STANDARD (emissive heads only), true for HIGH/ULTRA
var streetlight_pool_active: bool = false
var last_rider_scene_pos: Vector3 = Vector3.ZERO
var has_rider_scene_pos: bool = false

func _ready() -> void:
	if Engine.has_singleton("TrailscapeBridge"):
		bridge = Engine.get_singleton("TrailscapeBridge")

	foliage_shader = load("res://shaders/foliage_wind.gdshader") as Shader
	road_shader = load("res://shaders/road_detail.gdshader") as Shader
	terrain_shader = load("res://shaders/terrain_detail.gdshader") as Shader
	foliage_fringe_shader = load("res://shaders/foliage_fringe.gdshader") as Shader
	matte_shader = load("res://shaders/tile_matte.gdshader") as Shader
	matte_blend_shader = load("res://shaders/tile_matte_blend.gdshader") as Shader
	verge_fade_shader = load("res://shaders/verge_fade.gdshader") as Shader
	_load_water_shader()
	_load_building_shader()
	grass_shader = load("res://shaders/grass_wind.gdshader") as Shader
	ghost_shader = load("res://shaders/ghost_hologram.gdshader") as Shader
	gear_livery_shader = load("res://shaders/gear_livery.gdshader") as Shader
	_load_terrain_assets()
	_load_tree_library()
	_build_grass_tuft_mesh()

	# Load real 3D cyclist & bike models
	player_actor = _setup_rider_actor(player_rig, "res://indoor/models/rider.glb", false, {})
	_build_player_gear_attachments(player_actor)
	_setup_bike_lights(player_rig)
	_attach_contact_shadow(player_rig)
	_build_cockpit(player_rig)

	ghost_actor = _setup_rider_actor(ghost_rig, "res://indoor/models/ghost.glb", true, {})

	var pacer_kit := {
		"x_mat_jersey_low": [0.96, 0.62, 0.04],
		"x_mat_jersey_mid": [0.96, 0.62, 0.04],
		"x_mat_jersey_band": [0.10, 0.11, 0.14],
		"x_mat_jersey_up": [0.96, 0.62, 0.04],
		"x_mat_jersey_yoke": [0.96, 0.62, 0.04],
		"x_mat_jersey_side": [0.14, 0.15, 0.18],
		"x_mat_jersey_trim": [0.10, 0.11, 0.14],
		"x_mat_helmet": [0.98, 0.72, 0.10],
		"x_mat_frame": [0.95, 0.60, 0.05],
		"x_mat_frame_accent": [0.12, 0.12, 0.14],
	}
	pacer_actor = _setup_rider_actor(pacer_rig, "res://indoor/models/rider_lod.glb", false, pacer_kit)
	_attach_taillight_lens(pacer_rig)
	pacer_beacon = _build_holo_beacon(Color(0.96, 0.62, 0.04))
	pacer_rig.add_child(pacer_beacon)

	player_label = _make_label3d("You", Color(1.0, 1.0, 1.0), 2.02)
	player_rig.add_child(player_label)
	pacer_label = _make_label3d("RoboPacer", Color(1.0, 0.84, 0.25), 2.22)
	pacer_rig.add_child(pacer_label)
	ghost_label = _make_label3d("Ghost", Color(0.45, 0.94, 1.0), 2.02)
	ghost_rig.add_child(ghost_label)

	var pack_kits := [
		{
			"x_mat_jersey_low": [0.12, 0.44, 0.86],
			"x_mat_jersey_mid": [0.12, 0.44, 0.86],
			"x_mat_jersey_band": [0.95, 0.96, 0.98],
			"x_mat_jersey_up": [0.12, 0.44, 0.86],
			"x_mat_jersey_yoke": [0.12, 0.44, 0.86],
			"x_mat_helmet": [0.95, 0.96, 0.98],
			"x_mat_frame": [0.10, 0.12, 0.16],
		},
		{
			"x_mat_jersey_low": [0.84, 0.18, 0.18],
			"x_mat_jersey_mid": [0.84, 0.18, 0.18],
			"x_mat_jersey_band": [0.10, 0.11, 0.14],
			"x_mat_jersey_up": [0.84, 0.18, 0.18],
			"x_mat_jersey_yoke": [0.84, 0.18, 0.18],
			"x_mat_helmet": [0.12, 0.12, 0.14],
			"x_mat_frame": [0.82, 0.16, 0.16],
		},
		{
			"x_mat_jersey_low": [0.10, 0.64, 0.40],
			"x_mat_jersey_mid": [0.10, 0.64, 0.40],
			"x_mat_jersey_band": [0.96, 0.96, 0.96],
			"x_mat_jersey_up": [0.96, 0.96, 0.96],
			"x_mat_jersey_yoke": [0.10, 0.64, 0.40],
			"x_mat_helmet": [0.10, 0.64, 0.40],
			"x_mat_frame": [0.92, 0.93, 0.95],
		},
		{
			"x_mat_jersey_low": [0.94, 0.28, 0.60],
			"x_mat_jersey_mid": [0.94, 0.28, 0.60],
			"x_mat_jersey_band": [0.12, 0.14, 0.18],
			"x_mat_jersey_up": [0.94, 0.28, 0.60],
			"x_mat_jersey_yoke": [0.94, 0.28, 0.60],
			"x_mat_helmet": [0.95, 0.95, 0.97],
			"x_mat_frame": [0.16, 0.18, 0.22],
		},
		{
			"x_mat_jersey_low": [0.58, 0.26, 0.92],
			"x_mat_jersey_mid": [0.58, 0.26, 0.92],
			"x_mat_jersey_band": [0.96, 0.97, 0.99],
			"x_mat_jersey_up": [0.96, 0.97, 0.99],
			"x_mat_jersey_yoke": [0.58, 0.26, 0.92],
			"x_mat_helmet": [0.58, 0.26, 0.92],
			"x_mat_frame": [0.88, 0.90, 0.94],
		},
	]
	for i in range(5):
		var rig := Node3D.new()
		rig.visible = false
		pack_root.add_child(rig)
		var actor := _setup_rider_actor(rig, "res://indoor/models/rider_lod.glb", false, pack_kits[i])
		_attach_taillight_lens(rig)
		var p_name: String = str(PACK_RIDER_NAMES[i % PACK_RIDER_NAMES.size()])
		var p_lbl := _make_label3d(p_name, Color(0.95, 0.96, 1.0), 2.02)
		rig.add_child(p_lbl)
		pack_labels.append(p_lbl)
		pack_actors.append(actor)

	if not pending_avatar_payload.is_empty():
		_apply_avatar_appearance(player_actor, pending_avatar_payload)
	elif not pending_avatar_colors.is_empty():
		_apply_avatar_colors(player_actor, pending_avatar_colors)

	_setup_birds()
	_setup_particles()
	_setup_km_markers()
	_setup_streetlights()
	_apply_sky(15.5, 0.25)
	print("TrailscapeGodot: _ready complete, riderGlb=", player_actor.get("is_glb", false), " treeTemplates=", tree_meshes.size(), " shaders=", foliage_shader != null and road_shader != null and terrain_shader != null and water_shader != null and building_shader != null and grass_shader != null and ghost_shader != null and gear_livery_shader != null, " terrainTex=", terrain_textures.size())
	if bridge != null:
		bridge.call("notifyEngineReady", RenderingServer.get_video_adapter_name())

func _process(delta: float) -> void:
	anim_time += delta
	frame_count += 1
	_poll_commands()
	if gear_radar_active and gear_radar_led_mat != null and is_instance_valid(gear_radar_led_mat):
		var radar_pulse := 0.5 + 0.5 * sin(anim_time * 4.4)
		gear_radar_led_mat.emission_energy_multiplier = 1.6 + radar_pulse * 2.8
	if garage_mode:
		_update_garage_mode(delta)
	else:
		_poll_state(delta)
		_update_flags()
		if sky_mode == "DYNAMIC":
			_advance_dynamic_sky(delta)
	_update_stats()

func _poll_commands() -> void:
	if bridge == null:
		return
	for _i in range(24):
		var raw: String = str(bridge.call("pollCommandJson"))
		if raw.is_empty():
			return
		var parsed = JSON.parse_string(raw)
		if typeof(parsed) != TYPE_DICTIONARY:
			continue
		var kind: String = str(parsed.get("type", ""))
		if kind != "GARAGE_MODE" or bool(parsed.get("enabled", false)) != garage_mode:
			print("TrailscapeGodot: cmd=", kind)
		match kind:
			"LOAD_WORLD":
				_load_world(str(parsed.get("dir", "")))
			"LOAD_TEST_SCENE":
				_load_test_scene()
			"UNLOAD_WORLD":
				_unload_world()
			"GARAGE_MODE":
				var enabled: bool = bool(parsed.get("enabled", false))
				var orbit_deg: float = float(parsed.get("orbitDeg", 28.0))
				var dark_theme: bool = bool(parsed.get("darkTheme", false))
				var raw_ox: Variant = parsed.get("offsetX", 0.0)
				var raw_oy: Variant = parsed.get("offsetY", 0.0)
				var offset_x: float = float(raw_ox) if (raw_ox is float or raw_ox is int) else 0.0
				var offset_y: float = float(raw_oy) if (raw_oy is float or raw_oy is int) else 0.0
				if is_nan(offset_x) or is_inf(offset_x):
					offset_x = 0.0
				if is_nan(offset_y) or is_inf(offset_y):
					offset_y = 0.0
				offset_x = clampf(offset_x, -0.45, 0.45)
				offset_y = clampf(offset_y, -0.45, 0.45)
				if enabled:
					garage_target_orbit_deg = orbit_deg
					garage_target_offset_x = offset_x
					garage_target_offset_y = offset_y
					if not garage_mode:
						garage_dark_theme = dark_theme
						_enter_garage_mode()
					elif garage_dark_theme != dark_theme:
						garage_dark_theme = dark_theme
						_apply_garage_studio_theme(dark_theme)
				else:
					_exit_garage_mode()
			"AVATAR":
				pending_avatar_payload = parsed
				var cols = parsed.get("colors", {})
				if typeof(cols) == TYPE_DICTIONARY:
					pending_avatar_colors = cols
				_apply_avatar_appearance(player_actor, parsed)
				if tron_enabled and not garage_mode:
					_apply_tron_visual(true)
			"CAMERA":
				camera_mode = str(parsed.get("mode", "CHASE"))
				cam_snapped = true
			"SKY":
				if parsed.has("mode"):
					var next_mode := str(parsed.get("mode", "DAY")).to_upper()
					if next_mode == "DYNAMIC" and sky_mode != "DYNAMIC":
						dynamic_sky_phase = DYNAMIC_SKY_INITIAL_PHASE
						dynamic_sky_accum = 0.0
					sky_mode = next_mode
				else:
					sky_mode = "STATIC"
				if sky_mode == "DYNAMIC":
					_sync_dynamic_sky_params()
					_apply_atmosphere()
				else:
					_apply_sky(float(parsed.get("hour", 15.5)), float(parsed.get("haze", 0.25)))
			"SKY_MODE":
				var next_sky_mode := str(parsed.get("mode", "DAY")).to_upper()
				if next_sky_mode == "DYNAMIC" and sky_mode != "DYNAMIC":
					dynamic_sky_phase = DYNAMIC_SKY_INITIAL_PHASE
					dynamic_sky_accum = 0.0
				sky_mode = next_sky_mode
				if sky_mode == "DYNAMIC":
					_sync_dynamic_sky_params()
				_apply_atmosphere()
			"CONFETTI":
				if confetti_particles != null:
					confetti_particles.global_position = player_rig.global_position + Vector3(0.0, 3.0, 0.0)
					confetti_particles.restart()
					confetti_particles.emitting = true
			"SEGMENTS":
				_apply_segments_command(parsed)
			"SEGMENT_COMPLETE":
				var comp_seg_id: String = str(parsed.get("id", ""))
				var comp_finish_d: float = float(parsed.get("finishDistM", rider_dist))
				_trigger_segment_finish_confetti(comp_seg_id, comp_finish_d)
			"RIDE_ON":
				if rideon_particles != null:
					rideon_particles.global_position = player_rig.global_position + Vector3(0.0, 2.1, 0.0)
					rideon_particles.restart()
					rideon_particles.emitting = true
			"POWERUP":
				active_powerup_kind = str(parsed.get("kind", "NONE")).to_upper()
				_apply_powerup_material(active_powerup_kind)
			"TRON":
				tron_enabled = bool(parsed.get("enabled", false))
				if garage_mode:
					garage_saved_tron = tron_enabled
				else:
					_apply_tron_visual(tron_enabled)
			"WEATHER":
				rain_enabled = bool(parsed.get("rain", false))
				gravel_enabled = bool(parsed.get("gravel", false))
				snow_enabled = bool(parsed.get("snow", false))
				if not garage_mode:
					_apply_atmosphere()
			"GRAPHICS":
				if sun_light != null and is_instance_valid(sun_light):
					sun_light.shadow_enabled = bool(parsed.get("shadows", true))
					sun_light.directional_shadow_max_distance = clampf(float(parsed.get("shadowDist", 140.0)), 40.0, 260.0)
				var draw_far := clampf(float(parsed.get("drawDist", 1800.0)), 600.0, 3500.0)
				var res_scale := clampf(float(parsed.get("resScale", 1.0)), 0.65, 1.0)
				if garage_mode:
					garage_saved_state["cam_far"] = draw_far
					garage_saved_state["vp_scale"] = res_scale
				else:
					if camera != null and is_instance_valid(camera):
						camera.far = draw_far
					if get_viewport() != null:
						get_viewport().scaling_3d_scale = res_scale
				graphics_particles_enabled = bool(parsed.get("particles", true))
				if bird_root != null and is_instance_valid(bird_root):
					bird_root.visible = graphics_particles_enabled and not garage_mode
				if not graphics_particles_enabled:
					if draft_particles != null and is_instance_valid(draft_particles):
						draft_particles.emitting = false
					if rain_particles != null and is_instance_valid(rain_particles):
						rain_particles.emitting = false
					if gravel_particles != null and is_instance_valid(gravel_particles):
						gravel_particles.emitting = false
					if powerup_particles != null and is_instance_valid(powerup_particles):
						powerup_particles.emitting = false
					if segment_confetti_particles != null and is_instance_valid(segment_confetti_particles):
						segment_confetti_particles.emitting = false
				_sync_snow_particles()
				var new_veg_q := _parse_vegetation_quality(parsed)
				if new_veg_q != vegetation_quality:
					vegetation_quality = new_veg_q
					_update_vegetation_quality()
				_sync_streetlight_quality(new_veg_q)
				_sync_water_atmosphere()

func _apply_powerup_material(kind: String) -> void:
	if powerup_mat == null or not is_instance_valid(powerup_mat):
		return
	match kind:
		"FEATHER":
			powerup_mat.albedo_color = Color(0.10, 0.85, 0.55, 0.72)
			powerup_mat.emission = Color(0.10, 0.85, 0.55)
		"DRAFT":
			powerup_mat.albedo_color = Color(0.08, 0.68, 0.96, 0.72)
			powerup_mat.emission = Color(0.08, 0.68, 0.96)
		"ANVIL":
			powerup_mat.albedo_color = Color(0.96, 0.62, 0.06, 0.75)
			powerup_mat.emission = Color(0.96, 0.62, 0.06)
		_:
			powerup_mat.albedo_color = Color(0.24, 0.72, 1.0, 0.78)
			powerup_mat.emission = Color(0.24, 0.72, 1.0)

func _poll_state(delta: float) -> void:
	if bridge == null:
		return
	var raw: String = str(bridge.call("pollStateJson"))
	if raw.is_empty():
		return
	var s = JSON.parse_string(raw)
	if typeof(s) != TYPE_DICTIONARY:
		return

	var paused: bool = bool(s.get("paused", false))
	latest_power_w = int(s.get("powerW", 0))
	latest_ftp_w = maxf(100.0, float(s.get("ftpW", 220.0)))
	var r: Dictionary = s.get("rider", {})
	var target_dist: float = float(r.get("distM", rider_dist))
	rider_speed = float(r.get("speedMps", 0.0))
	rider_cadence = float(r.get("cadenceRpm", 0.0))
	var jumped_dist: bool = absf(target_dist - rider_dist) > 25.0
	if jumped_dist:
		rider_dist = target_dist
		prev_rider_dist = rider_dist
		has_prev_rider_dist = true
		gates_dirty = true
		km_markers_dirty = true
	else:
		rider_dist = lerpf(rider_dist, target_dist, clampf(delta * 8.0, 0.0, 1.0))
		if has_prev_rider_dist and not paused:
			_check_segment_finish_crossing(prev_rider_dist, rider_dist)
		prev_rider_dist = rider_dist
		has_prev_rider_dist = true

	if not paused:
		var eff_cadence := rider_cadence
		if eff_cadence < 1.0 and rider_speed > 0.5:
			eff_cadence = clampf(rider_speed * 8.5, 45.0, 92.0)
		_animate_actor(player_actor, delta, rider_speed, eff_cadence)

	if track_e.size() < 2:
		return

	# Floating origin recenter every 1500 m
	var rider_pose := _pose_at(rider_dist)
	var rider_world: Vector3 = rider_pose["pos"]
	if (rider_world - floating_origin).length() > 1500.0:
		floating_origin = Vector3(roundf(rider_world.x / 256.0) * 256.0, 0.0, roundf(rider_world.z / 256.0) * 256.0)
		world_root.position = -floating_origin
		arch_root.position = -floating_origin
		if km_marker_root != null and is_instance_valid(km_marker_root):
			km_marker_root.position = -floating_origin

	# Place player with realistic cornering lean & standing-climb / aero-tuck posture
	var lane_r: float = 0.85
	var heading_deg: float = rider_pose["heading"]
	var grade_pct: float = rider_pose["grade"]
	var right_vec := Vector3(cos(deg_to_rad(heading_deg)), 0.0, sin(deg_to_rad(heading_deg)))
	var fwd_vec := Vector3(sin(deg_to_rad(heading_deg)), 0.0, -cos(deg_to_rad(heading_deg)))
	var p_pos: Vector3 = (rider_world + right_vec * lane_r) - floating_origin
	var crank_val: float = float(player_actor.get("crank", 0.0))
	var target_roll: float = _rider_roll(rider_dist, rider_speed, grade_pct, rider_cadence, crank_val)
	if cam_snapped:
		smoothed_rider_roll = target_roll
	else:
		smoothed_rider_roll = lerpf(smoothed_rider_roll, target_roll, 1.0 - exp(-delta / 0.30))
	_place_rig(player_rig, p_pos, heading_deg, grade_pct, smoothed_rider_roll)

	# Standing climb (Wiegetritt) when climbing steep grades (>= 6.5%)
	var want_stand := 1.0 if (grade_pct >= 6.5 and rider_speed > 1.0 and not paused) else 0.0
	standing_blend = lerpf(standing_blend, want_stand, clampf(delta * 3.0, 0.0, 1.0))

	# Aero-tuck on fast descents or high-speed coasting
	var want_aero := 1.0 if (not paused and standing_blend < 0.2 and ((grade_pct <= -2.5 and rider_speed >= 11.8) or (rider_speed >= 13.8 and rider_cadence < 20.0))) else 0.0
	aero_blend = lerpf(aero_blend, want_aero, clampf(delta * 3.0, 0.0, 1.0))

	var mnode_raw: Variant = player_actor.get("model", null)
	if mnode_raw != null and is_instance_valid(mnode_raw) and mnode_raw is Node3D:
		var mnode: Node3D = mnode_raw as Node3D
		var is_handlebar := (camera_mode == "HANDLEBAR")
		mnode.visible = not is_handlebar
		mnode.position.y = standing_blend * (0.09 + sin(crank_val * TAU * 2.0) * 0.015) - 0.085 * aero_blend
		mnode.position.z = standing_blend * 0.06 + 0.05 * aero_blend
		mnode.rotation.x = standing_blend * deg_to_rad(4.5) + deg_to_rad(9.0) * aero_blend
	if cockpit_root != null and is_instance_valid(cockpit_root):
		cockpit_root.visible = (camera_mode == "HANDLEBAR")
		if cockpit_root.visible:
			_update_cockpit_display(s, grade_pct)
	if player_label != null and is_instance_valid(player_label):
		player_label.visible = (camera_mode != "HANDLEBAR")
		if latest_power_w > 0:
			var pct: float = float(latest_power_w) / maxf(100.0, latest_ftp_w)
			var zone_idx: int = 1
			var zone_col: Color = Color(0.58, 0.64, 0.72)
			if pct >= 1.21:
				zone_idx = 6
				zone_col = Color(0.96, 0.25, 0.37)
			elif pct >= 1.06:
				zone_idx = 5
				zone_col = Color(0.99, 0.40, 0.10)
			elif pct >= 0.91:
				zone_idx = 4
				zone_col = Color(0.96, 0.62, 0.04)
			elif pct >= 0.76:
				zone_idx = 3
				zone_col = Color(0.06, 0.73, 0.51)
			elif pct >= 0.56:
				zone_idx = 2
				zone_col = Color(0.22, 0.74, 0.97)
			player_label.text = "%d W · Z%d" % [latest_power_w, zone_idx]
			player_label.modulate = zone_col
		else:
			player_label.text = "%d km/h" % int(roundf(rider_speed * 3.6))
			player_label.modulate = Color(1.0, 1.0, 1.0)

	# Ghost
	if s.has("ghost") and s["ghost"] != null:
		var g: Dictionary = s["ghost"]
		var gp := _pose_at(float(g.get("distM", 0.0)))
		var g_right := Vector3(cos(deg_to_rad(gp["heading"])), 0.0, sin(deg_to_rad(gp["heading"])))
		_place_rig(ghost_rig, (gp["pos"] - g_right * 0.85) - floating_origin, gp["heading"], gp["grade"], 0.0)
		if not paused:
			_animate_actor(ghost_actor, delta, float(g.get("speedMps", 8.0)), float(g.get("cadenceRpm", 80.0)))
		ghost_rig.visible = true
	else:
		ghost_rig.visible = false

	# RoboPacer + glowing Holo-Beacon
	if s.has("pacer") and s["pacer"] != null:
		var pc: Dictionary = s["pacer"]
		var pp := _pose_at(float(pc.get("distM", 0.0)))
		var p_right := Vector3(cos(deg_to_rad(pp["heading"])), 0.0, sin(deg_to_rad(pp["heading"])))
		_place_rig(pacer_rig, (pp["pos"] + p_right * 0.85) - floating_origin, pp["heading"], pp["grade"], 0.0)
		if not paused:
			_animate_actor(pacer_actor, delta, float(pc.get("speedMps", 9.0)), float(pc.get("cadenceRpm", 85.0)))
		pacer_rig.visible = true
		if pacer_beacon != null and is_instance_valid(pacer_beacon):
			pacer_beacon.position.y = sin(anim_time * 2.8) * 0.14
			pacer_beacon.rotation.y = anim_time * 1.4
	else:
		pacer_rig.visible = false

	# Peloton / Ambient Riders (independently visible in Free Ride AND RoboPacer mode)
	var pack_arr: Array = s.get("pack", [])
	var staggers := [-0.80, 0.72, -0.52, 0.90, -0.15]
	for i in range(pack_actors.size()):
		var pa: Dictionary = pack_actors[i]
		var pr_raw: Variant = pa.get("root", null)
		if pr_raw == null or not is_instance_valid(pr_raw) or not (pr_raw is Node3D):
			continue
		var pr: Node3D = pr_raw as Node3D
		if i < pack_arr.size():
			var item: Dictionary = pack_arr[i]
			var b_pose := _pose_at(float(item.get("distM", 0.0)))
			var b_right := Vector3(cos(deg_to_rad(b_pose["heading"])), 0.0, sin(deg_to_rad(b_pose["heading"])))
			var default_lat: float = float(staggers[i % staggers.size()])
			var lat_off: float = float(item.get("lat", default_lat))
			var clamped_lat: float = clampf(0.85 + lat_off, -1.25, 1.45)
			_place_rig(pr, (b_pose["pos"] + b_right * clamped_lat) - floating_origin, b_pose["heading"], b_pose["grade"], 0.0)
			if not paused:
				var b_spd := float(item.get("speedMps", 8.5))
				var b_cad := float(item.get("cadenceRpm", clampf(b_spd * 9.0, 65.0, 92.0)))
				_animate_actor(pa, delta, b_spd, b_cad)
			if i < pack_labels.size():
				var pl: Label3D = pack_labels[i] as Label3D
				if pl != null and is_instance_valid(pl):
					var p_name: String = str(item.get("name", PACK_RIDER_NAMES[i % PACK_RIDER_NAMES.size()]))
					pl.text = "%s · %d km/h" % [p_name, int(roundf(float(item.get("speedMps", 8.5)) * 3.6))]
					pl.visible = (camera_mode != "DRONE")
			pr.visible = true
		else:
			pr.visible = false

	# Draft slipstream, rain & surface/wet rear-wheel spray GPU particles
	if draft_particles != null and is_instance_valid(draft_particles):
		var drafting: bool = bool(s.get("drafting", false))
		draft_particles.emitting = graphics_particles_enabled and drafting and not paused
		draft_particles.global_position = p_pos + Vector3(0.0, 1.05, 0.0)
		draft_particles.rotation.y = deg_to_rad(180.0 - heading_deg)
	if powerup_particles != null and is_instance_valid(powerup_particles):
		var pu_on: bool = graphics_particles_enabled and not paused and active_powerup_kind != "NONE" and active_powerup_kind != ""
		powerup_particles.emitting = pu_on
		powerup_particles.global_position = p_pos + Vector3(0.0, 0.95, 0.0)
		powerup_particles.rotation.y = deg_to_rad(180.0 - heading_deg)
	if rain_particles != null and is_instance_valid(rain_particles):
		rain_particles.emitting = graphics_particles_enabled and rain_enabled and not paused
		rain_particles.global_position = p_pos + Vector3(0.0, 6.5, 0.0)
	if gravel_particles != null and is_instance_valid(gravel_particles):
		var surface_name: String = str(s.get("surface", "ASPHALT")).to_upper()
		var loose_surface: bool = (
			gravel_enabled
			or "GRAVEL" in surface_name
			or "DIRT" in surface_name
			or "COMPACTED" in surface_name
			or "UNPAVED" in surface_name
		)
		var spray_active: bool = graphics_particles_enabled and not paused and rider_speed > 3.0 and (rain_enabled or loose_surface)
		gravel_particles.emitting = spray_active
		gravel_particles.global_position = p_pos - fwd_vec * 0.72 + Vector3(0.0, 0.18, 0.0)
		gravel_particles.rotation.y = deg_to_rad(180.0 - heading_deg)
		if gravel_mat != null and is_instance_valid(gravel_mat) and spray_active:
			gravel_mat.albedo_color = Color(0.62, 0.67, 0.72, 0.20) if rain_enabled else Color(0.60, 0.53, 0.42, 0.22)

	# Smoothly transition road, terrain, water & vegetation wetness for rain reflections & ripples
	var target_wet := 1.0 if rain_enabled else 0.0
	if absf(current_wetness - target_wet) > 0.005:
		current_wetness = lerpf(current_wetness, target_wet, clampf(delta * 1.4, 0.0, 1.0))
		if absf(current_wetness - target_wet) <= 0.005:
			current_wetness = target_wet
		road_materials = _sync_shader_param(road_materials, "wetness", current_wetness)
		matte_materials = _sync_shader_param(matte_materials, "wetness", current_wetness)
		terrain_materials = _sync_shader_param(terrain_materials, "wetness", current_wetness)
		water_materials = _sync_shader_param(water_materials, "wetness", current_wetness)
		if grass_material != null and is_instance_valid(grass_material):
			grass_material.set_shader_parameter("wetness", current_wetness)

	# Smoothly transition winter snow-dusted surface frosting & keep snowfall centered on camera
	var target_snow: float = 1.0 if _is_winter_active() else 0.0
	if absf(current_snow_amount - target_snow) > 0.005:
		current_snow_amount = lerpf(current_snow_amount, target_snow, clampf(delta * 1.4, 0.0, 1.0))
		if absf(current_snow_amount - target_snow) <= 0.005:
			current_snow_amount = target_snow
		_sync_shader_snow_amount()

	last_rider_scene_pos = p_pos
	has_rider_scene_pos = true
	_update_birds(delta, p_pos)
	_update_camera(delta, p_pos, heading_deg, grade_pct)
	_update_snow_particles(p_pos)
	if gates_dirty or absf(rider_dist - last_gate_update_dist) >= 10.0:
		_update_segment_gates_window(rider_dist)
	if km_markers_dirty or absf(rider_dist - last_km_update_dist) >= 15.0:
		_update_km_markers(rider_dist)
	_stream_tiles(rider_dist)
	_update_streetlights(p_pos)

# ==============================================================================
# World & Tile Streaming + Visual Enhancement
# ==============================================================================

func _ensure_world_transition_clean() -> void:
	var had_garage := garage_mode or not garage_saved_state.is_empty() or (garage_studio_root != null and is_instance_valid(garage_studio_root) and garage_studio_root.visible)
	if garage_mode:
		_exit_garage_mode()
	else:
		garage_frames_rendered = 0
		garage_ready_notified = false
		garage_saved_state.clear()
		if garage_studio_root != null and is_instance_valid(garage_studio_root):
			garage_studio_root.visible = false
		if world_root != null and is_instance_valid(world_root):
			world_root.visible = true
		if arch_root != null and is_instance_valid(arch_root):
			arch_root.visible = true
		if km_marker_root != null and is_instance_valid(km_marker_root):
			km_marker_root.visible = true
		if pack_root != null and is_instance_valid(pack_root):
			pack_root.visible = true
		if bird_root != null and is_instance_valid(bird_root):
			bird_root.visible = graphics_particles_enabled
		if streetlight_root != null and is_instance_valid(streetlight_root):
			streetlight_root.visible = true
		active_powerup_kind = "NONE"
		if powerup_particles != null and is_instance_valid(powerup_particles):
			powerup_particles.emitting = false
			powerup_particles.visible = true
		if segment_confetti_particles != null and is_instance_valid(segment_confetti_particles):
			segment_confetti_particles.emitting = false
			segment_confetti_particles.visible = true
		_sync_snow_particles()
		if sun_light != null and is_instance_valid(sun_light):
			sun_light.visible = true
		if camera != null and is_instance_valid(camera):
			camera.near = 0.15
			if camera.far < 100.0:
				camera.far = 1800.0
		if world_env != null and is_instance_valid(world_env) and world_env.environment != null:
			var env := world_env.environment
			if env.background_mode != Environment.BG_SKY:
				env.background_mode = Environment.BG_SKY
			env.fog_enabled = true
			env.ambient_light_source = Environment.AMBIENT_SOURCE_SKY
		if had_garage:
			_apply_atmosphere()
			print("TrailscapeGodot: garage->world cleanup ok")
	rider_dist = 0.0
	rider_speed = 0.0
	rider_cadence = 0.0
	standing_blend = 0.0
	aero_blend = 0.0
	smoothed_rider_roll = 0.0
	prev_rider_dist = 0.0
	has_prev_rider_dist = false
	segment_confetti_times.clear()
	cam_snapped = true
	if player_rig != null and is_instance_valid(player_rig):
		player_rig.visible = true
	var mnode_raw: Variant = player_actor.get("model", null)
	if mnode_raw != null and is_instance_valid(mnode_raw) and mnode_raw is Node3D:
		var mnode := mnode_raw as Node3D
		mnode.visible = (camera_mode != "HANDLEBAR")
		mnode.position = Vector3.ZERO
		mnode.rotation = Vector3.ZERO

func _load_world(dir_path: String) -> void:
	_ensure_world_transition_clean()
	world_dir = dir_path
	_clear_tiles()
	segments_received = false
	route_segments.clear()
	gate_specs.clear()
	var manifest_path := dir_path.path_join("manifest.json")
	print("TrailscapeGodot: _load_world ", manifest_path)
	if not FileAccess.file_exists(manifest_path):
		print("TrailscapeGodot: manifest missing at ", manifest_path)
		if bridge != null:
			bridge.call("notifyFailure", "BAD_WORLD", "manifest.json fehlt: " + manifest_path)
		return
	var f := FileAccess.open(manifest_path, FileAccess.READ)
	if f == null:
		print("TrailscapeGodot: manifest open failed at ", manifest_path)
		if bridge != null:
			bridge.call("notifyFailure", "BAD_WORLD", "manifest.json unlesbar: " + manifest_path)
		return
	var data = JSON.parse_string(f.get_as_text())
	f.close()
	if typeof(data) != TYPE_DICTIONARY or not data.has("track"):
		print("TrailscapeGodot: invalid manifest JSON")
		return
	var tr: Dictionary = data["track"]
	track_length_m = float(tr.get("lengthM", 0.0))
	track_step_m = float(tr.get("stepM", 5.0))
	track_loop = bool(tr.get("loop", false))
	track_e = PackedFloat32Array(tr.get("e", []))
	track_n = PackedFloat32Array(tr.get("n", []))
	track_u = PackedFloat32Array(tr.get("u", []))
	var raw_surfaces: Variant = tr.get("surfaces", [])
	track_surfaces = raw_surfaces if typeof(raw_surfaces) == TYPE_ARRAY else []
	tiles_meta = data.get("tiles", [])
	print("TrailscapeGodot: loaded track pts=", track_e.size(), " tiles=", tiles_meta.size())
	if track_e.size() >= 2:
		var start_pose := _pose_at(0.0)
		var sw: Vector3 = start_pose["pos"]
		floating_origin = Vector3(roundf(sw.x / 256.0) * 256.0, 0.0, roundf(sw.z / 256.0) * 256.0)
		world_root.position = -floating_origin
		arch_root.position = -floating_origin
		if km_marker_root != null and is_instance_valid(km_marker_root):
			km_marker_root.position = -floating_origin
	cam_snapped = true
	_build_track_seg_grid()
	_place_route_arches()
	_place_roadside_posts()
	_update_km_markers(0.0)
	_stream_tiles(0.0)
	if track_e.size() >= 2:
		var sp := _pose_at(0.0)
		var sp_right := Vector3(cos(deg_to_rad(float(sp["heading"]))), 0.0, sin(deg_to_rad(float(sp["heading"]))))
		var start_p_pos := ((sp["pos"] as Vector3) + sp_right * 0.85) - floating_origin
		last_rider_scene_pos = start_p_pos
		has_rider_scene_pos = true
		_update_streetlights(start_p_pos)
		_update_snow_particles(start_p_pos)
	if bridge != null:
		bridge.call("notifyWorldReady")

func _load_test_scene() -> void:
	_ensure_world_transition_clean()
	_clear_tiles()
	segments_received = false
	route_segments.clear()
	gate_specs.clear()
	track_length_m = 3000.0
	track_step_m = 25.0
	track_loop = true
	var count := 121
	track_e.resize(count)
	track_n.resize(count)
	track_u.resize(count)
	var radius := 3000.0 / TAU
	for i in range(count):
		var a := float(i) / float(count - 1) * TAU
		track_e[i] = cos(a) * radius
		track_n[i] = sin(a) * radius
		track_u[i] = sin(a * 2.0) * 18.0
	track_surfaces = [{"fromM": 0.0, "toM": 3000.0, "kind": "ASPHALT", "highway": "tertiary", "widthM": 5.0}]
	tiles_meta = []
	floating_origin = Vector3.ZERO
	if world_root != null and is_instance_valid(world_root):
		world_root.position = Vector3.ZERO
	if arch_root != null and is_instance_valid(arch_root):
		arch_root.position = Vector3.ZERO
	if km_marker_root != null and is_instance_valid(km_marker_root):
		km_marker_root.position = Vector3.ZERO
	cam_snapped = true
	_build_track_seg_grid()
	_place_route_arches()
	_place_roadside_posts()
	_update_km_markers(0.0)
	if vegetation_quality > 0:
		_spawn_roadside_vegetation()
	if bridge != null:
		bridge.call("notifyWorldReady")

func _unload_world() -> void:
	_clear_tiles()
	segments_received = false
	route_segments.clear()
	gate_specs.clear()
	segment_confetti_times.clear()
	prev_rider_dist = 0.0
	has_prev_rider_dist = false
	world_dir = ""
	track_length_m = 0.0
	track_step_m = 5.0
	track_loop = false
	track_e = PackedFloat32Array()
	track_n = PackedFloat32Array()
	track_u = PackedFloat32Array()
	tiles_meta = []
	rider_dist = 0.0
	rider_speed = 0.0
	rider_cadence = 0.0
	standing_blend = 0.0
	aero_blend = 0.0
	smoothed_rider_roll = 0.0
	floating_origin = Vector3.ZERO
	if world_root != null and is_instance_valid(world_root):
		world_root.position = Vector3.ZERO
	if arch_root != null and is_instance_valid(arch_root):
		arch_root.position = Vector3.ZERO
	if km_marker_root != null and is_instance_valid(km_marker_root):
		km_marker_root.position = Vector3.ZERO
	active_powerup_kind = "NONE"
	if powerup_particles != null and is_instance_valid(powerup_particles):
		powerup_particles.emitting = false
	if segment_confetti_particles != null and is_instance_valid(segment_confetti_particles):
		segment_confetti_particles.emitting = false
	if snow_particles != null and is_instance_valid(snow_particles):
		snow_particles.emitting = false
		snow_particles.visible = false
	if ghost_rig != null and is_instance_valid(ghost_rig):
		ghost_rig.visible = false
	if pacer_rig != null and is_instance_valid(pacer_rig):
		pacer_rig.visible = false
	for pa in pack_actors:
		var pr_raw: Variant = pa.get("root", null)
		if pr_raw != null and is_instance_valid(pr_raw) and pr_raw is Node3D:
			(pr_raw as Node3D).visible = false

func _tile_anchor_enu(t: Dictionary) -> Vector3:
	var anchor_e := float(t.get("anchorE", 0.0))
	var anchor_n := float(t.get("anchorN", 0.0))
	var anchor_u := float(t.get("anchorU", 0.0))
	var anchor_arr: Variant = t.get("anchor", null)
	if typeof(anchor_arr) == TYPE_ARRAY and (anchor_arr as Array).size() >= 3:
		var arr := anchor_arr as Array
		anchor_e = float(arr[0])
		anchor_n = float(arr[1])
		anchor_u = float(arr[2])
	return Vector3(anchor_e, anchor_n, anchor_u)

func _stream_tiles(dist_m: float) -> void:
	if tiles_meta.is_empty() or world_dir.is_empty():
		return
	var local_d := fposmod(dist_m, track_length_m) if (track_loop and track_length_m > 0.0) else clampf(dist_m, 0.0, track_length_m)
	var needed: Dictionary = {}
	for t in tiles_meta:
		var tid: String = str(t.get("id", ""))
		var shows: Array = t.get("show", [])
		for r in shows:
			if typeof(r) == TYPE_ARRAY and r.size() >= 2:
				if local_d >= float(r[0]) - 90.0 and local_d <= float(r[1]) + 260.0:
					needed[tid] = t
					break

	# Unload unneeded
	var tiles_changed := false
	for tid in loaded_tiles.keys():
		if not needed.has(tid):
			var node_raw: Variant = loaded_tiles[tid]
			loaded_tiles.erase(tid)
			if node_raw != null and is_instance_valid(node_raw) and node_raw is Node3D:
				var node := node_raw as Node3D
				_drop_vegetation_for_owner(node)
				if node.get_parent() != null:
					node.get_parent().remove_child(node)
				node.queue_free()
			if streetlight_tile_lamps.has(tid):
				streetlight_tile_lamps.erase(tid)
				streetlight_dirty = true
			tiles_changed = true

	# Prioritize L0 near tiles first, then L1, then L2
	var max_per_frame := 6 if loaded_tiles.size() < 6 else 2
	var loaded_now := 0
	var ordered_ids := needed.keys()
	ordered_ids.sort_custom(func(a, b):
		var sa := str(a)
		var sb := str(b)
		var la := 0 if sa.begins_with("L0_") else (1 if sa.begins_with("L1_") else 2)
		var lb := 0 if sb.begins_with("L0_") else (1 if sb.begins_with("L1_") else 2)
		return la < lb
	)

	for tid in ordered_ids:
		if not loaded_tiles.has(tid):
			var t: Dictionary = needed[tid]
			var rel_file: String = str(t.get("file", "tiles/" + tid + ".glb"))
			var glb_path := world_dir.path_join(rel_file)
			if FileAccess.file_exists(glb_path):
				var doc := GLTFDocument.new()
				var state := GLTFState.new()
				var err := doc.append_from_file(glb_path, state)
				if err == OK:
					var scene_node := doc.generate_scene(state)
					if scene_node is Node3D and is_instance_valid(scene_node):
						var tile_node := scene_node as Node3D
						var anchor := _tile_anchor_enu(t)
						tile_node.position = Vector3(anchor.x, anchor.z, -anchor.y)
						tile_node.set_meta("tile_meta", t)
						_enhance_tile_materials(tile_node)
						if str(tid).begins_with("L0_"):
							_upgrade_tile_trees(tile_node)
							if vegetation_quality > 0:
								_spawn_roadside_vegetation(tile_node, t)
							_register_tile_streetlights(tile_node, t, str(tid))
						if world_root != null and is_instance_valid(world_root):
							world_root.add_child(tile_node)
							loaded_tiles[tid] = tile_node
							tiles_changed = true
							loaded_now += 1
							if loaded_now >= max_per_frame:
								break
						else:
							tile_node.queue_free()
					elif scene_node != null and is_instance_valid(scene_node):
						scene_node.queue_free()

	if tiles_changed:
		_update_coarse_terrain_subs()
		_prune_vegetation_nodes()

func _update_coarse_terrain_subs() -> void:
	for tid in loaded_tiles.keys():
		var parts := str(tid).split("_")
		if parts.size() != 3 or not parts[0].begins_with("L"):
			continue
		var level := int(parts[0].substr(1))
		if level < 1:
			continue
		var ix := int(parts[1])
		var iy := int(parts[2])
		var root_raw: Variant = loaded_tiles[tid]
		if root_raw == null or not is_instance_valid(root_raw) or not (root_raw is Node3D):
			continue
		var root := root_raw as Node3D
		if root.is_queued_for_deletion():
			continue
		var fine_level := level - 1
		for i in range(4):
			for j in range(4):
				var fine_id := "L%d_%d_%d" % [fine_level, ix * 4 + i, iy * 4 + j]
				var sub_name := "terrain_sub_%d_%d" % [i, j]
				var sub := _find_node_by_name(root, sub_name)
				if sub != null and is_instance_valid(sub):
					sub.visible = not loaded_tiles.has(fine_id)

func _clear_tiles() -> void:
	_clear_roadside_vegetation()
	_clear_streetlights()
	track_surfaces.clear()
	track_seg_grid.clear()
	for node_raw in loaded_tiles.values():
		if node_raw != null and is_instance_valid(node_raw) and node_raw is Node:
			var node := node_raw as Node
			if node.get_parent() != null:
				node.get_parent().remove_child(node)
			node.queue_free()
	loaded_tiles.clear()
	if world_root != null and is_instance_valid(world_root):
		for wchild in world_root.get_children():
			if is_instance_valid(wchild) and wchild.has_meta("tile_meta"):
				world_root.remove_child(wchild)
				wchild.queue_free()
	foliage_materials.clear()
	matte_materials.clear()
	road_materials.clear()
	terrain_materials.clear()
	water_materials.clear()
	building_materials.clear()
	route_arches.clear()
	animated_flags.clear()
	_clear_segment_gates()
	_hide_km_marker_pool()
	if arch_root != null and is_instance_valid(arch_root):
		for child in arch_root.get_children():
			if is_instance_valid(child):
				arch_root.remove_child(child)
				child.queue_free()

# Ton je Herkunft: In die Kachel gebackene Baeume sind dunkler und gruener gefaerbt als
# die Bibliothek — ohne Abgleich springt die Farbe, wo der eine in den anderen uebergeht.
const TREE_LOD_NEAR_M: float = 52.0
const FOLIAGE_TINT_LIBRARY := Vector3(0.76, 0.80, 1.05)
const FOLIAGE_TINT_BAKED := Vector3(1.18, 1.00, 1.85)
const FOLIAGE_TINT_BARK := Vector3(0.72, 0.68, 0.62)
const FOLIAGE_TINT_BLOB := Vector3(0.95, 0.90, 0.90)

func _make_wind_foliage_material(orig: StandardMaterial3D, tint: Vector3 = FOLIAGE_TINT_LIBRARY, cutout: bool = true, lod: float = 0.0) -> Material:
	if foliage_shader == null or orig.albedo_texture == null:
		var sm := orig.duplicate() as StandardMaterial3D
		sm.cull_mode = BaseMaterial3D.CULL_DISABLED
		sm.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA_SCISSOR
		sm.alpha_scissor_threshold = 0.45
		sm.roughness = 0.82
		sm.backlight_enabled = true
		sm.backlight = Color(0.28, 0.40, 0.14)
		return sm
	var tex: Texture2D = orig.albedo_texture
	if cutout:
		tex = _foliage_atlas(tex, tint == FOLIAGE_TINT_LIBRARY)
	var sh := ShaderMaterial.new()
	sh.shader = foliage_shader
	sh.set_shader_parameter("albedo_tex", tex)
	sh.set_shader_parameter("albedo_color", orig.albedo_color)
	sh.set_shader_parameter("atlas_size", float(tex.get_width()))
	sh.set_shader_parameter("cutout", 1.0 if cutout else 0.0)
	sh.set_shader_parameter("tint", tint)
	sh.set_shader_parameter("tile_atlas", 1.0 if cutout and tint == FOLIAGE_TINT_BAKED else 0.0)
	sh.set_shader_parameter("lod_mode", lod)
	sh.set_shader_parameter("lod_range", Vector2(TREE_LOD_NEAR_M - 12.0, TREE_LOD_NEAR_M))
	sh.set_shader_parameter("snow_amount", current_snow_amount)
	foliage_materials.append(weakref(sh))
	# Weicher Blattsaum: ab "Hoch" fuer nahe Baeume, auf "Ultra" fuer alle
	if cutout and foliage_fringe_shader != null and vegetation_quality >= (1 if lod > 0.0 else 2):
		var fringe := sh.duplicate() as ShaderMaterial
		fringe.shader = foliage_fringe_shader
		sh.next_pass = fringe
		foliage_materials.append(weakref(fringe))
	return sh

# Rinde laeuft ueber denselben Shader, damit sie beim Stufenwechsel mitblendet.
func _make_bark_material(orig: StandardMaterial3D, lod: float) -> Material:
	var mat := _make_wind_foliage_material(orig, FOLIAGE_TINT_BARK, false, lod)
	if mat is ShaderMaterial:
		(mat as ShaderMaterial).set_shader_parameter("bark", 1.0)
	return mat

# Feiner gezeichneter Laubatlas (`tool/indoor-dev/baeume/laubatlas.py`) mit denselben
# Feldern. Kennt das Paket eine andere Aufteilung, bleibt seine eigene Textur.
func _foliage_atlas(orig: Texture2D, library: bool) -> Texture2D:
	var key := "bibliothek" if library else "kachel"
	if not foliage_atlases.has(key):
		foliage_atlases[key] = _load_image_texture_res("res://textures/foliage/atlas_%s.png" % key, false)
	var fine: Texture2D = foliage_atlases[key]
	if fine == null or orig.get_width() != 512 or orig.get_height() != 512:
		return orig
	if library:
		return fine
	# Stichprobe: Boden zwischen den Feldern leer, Motivmitten belegt (512er-Raster)
	var img := orig.get_image()
	if img == null or img.is_compressed():
		return orig
	for p in [Vector2i(128, 110), Vector2i(384, 160), Vector2i(64, 370), Vector2i(192, 440), Vector2i(320, 375), Vector2i(320, 445)]:
		if img.get_pixelv(p).a < 0.5:
			return orig
	for p in [Vector2i(20, 230), Vector2i(260, 10), Vector2i(128, 270), Vector2i(500, 270)]:
		if img.get_pixelv(p).a > 0.5:
			return orig
	return fine

func _road_tint(mname: String) -> Color:
	# Trockener Asphalt liegt um Albedo 0,12; die Belagsbilder sind heller.
	if "asphalt" in mname or "plain" in mname or "patch" in mname:
		return Color(0.50, 0.475, 0.43)
	if "gravel" in mname or "compacted" in mname:
		return Color(0.80, 0.77, 0.72)
	return Color(0.80, 0.79, 0.77)

# Alles ohne eigenen Shader: Kanten, Markierungen, Pfosten, Zaeune, Bordsteine.
func _make_matte_material(orig: StandardMaterial3D, mname: String) -> Material:
	if matte_shader == null or matte_blend_shader == null:
		orig.metallic_specular = 0.12
		return orig
	var sh := ShaderMaterial.new()
	sh.shader = matte_blend_shader if orig.transparency == BaseMaterial3D.TRANSPARENCY_ALPHA or orig.transparency == BaseMaterial3D.TRANSPARENCY_ALPHA_DEPTH_PRE_PASS else matte_shader
	if orig.albedo_texture != null:
		sh.set_shader_parameter("albedo_tex", orig.albedo_texture)
	sh.set_shader_parameter("albedo_color", orig.albedo_color)
	var is_road := (mname.begins_with("x_mat_route_") or mname.begins_with("x_mat_road_")) and not ("marking" in mname)
	var t := _road_tint(mname) if is_road else Color(1.0, 1.0, 1.0)
	sh.set_shader_parameter("tint", Vector3(t.r, t.g, t.b))
	sh.set_shader_parameter("wetness", current_wetness)
	sh.set_shader_parameter("snow_amount", current_snow_amount)
	matte_materials.append(weakref(sh))
	return sh

func _make_road_detail_material(orig: StandardMaterial3D, mname: String) -> Material:
	if road_shader == null or orig.albedo_texture == null:
		orig.roughness = 0.80 if "asphalt" in mname else 0.92
		orig.metallic = 0.0
		return orig
	var sh := ShaderMaterial.new()
	sh.shader = road_shader
	sh.set_shader_parameter("albedo_tex", orig.albedo_texture)
	sh.set_shader_parameter("albedo_color", orig.albedo_color)
	var is_asphalt := "asphalt" in mname
	sh.set_shader_parameter("route_lanes", 1.0 if mname == "mat_route_asphalt" else 0.0)
	sh.set_shader_parameter("base_roughness", 0.80 if is_asphalt else 0.92)
	var rt := _road_tint(mname)
	sh.set_shader_parameter("surface_tint", Vector3(rt.r, rt.g, rt.b))
	sh.set_shader_parameter("grain_strength", 0.08 if is_asphalt else 0.13)
	sh.set_shader_parameter("wetness", current_wetness)
	sh.set_shader_parameter("snow_amount", current_snow_amount)
	road_materials.append(weakref(sh))
	return sh

func _sync_shader_param(refs: Array, param_name: String, val: float) -> Array:
	var alive: Array = []
	for wr in refs:
		if wr is WeakRef:
			var ref: Variant = (wr as WeakRef).get_ref()
			if ref != null and is_instance_valid(ref) and ref is ShaderMaterial:
				(ref as ShaderMaterial).set_shader_parameter(param_name, val)
				alive.append(wr)
	return alive

func _sync_shader_snow_amount() -> void:
	road_materials = _sync_shader_param(road_materials, "snow_amount", current_snow_amount)
	water_materials = _sync_shader_param(water_materials, "snow_amount", current_snow_amount)
	matte_materials = _sync_shader_param(matte_materials, "snow_amount", current_snow_amount)
	foliage_materials = _sync_shader_param(foliage_materials, "snow_amount", current_snow_amount)
	terrain_materials = _sync_shader_param(terrain_materials, "snow_amount", current_snow_amount)
	building_materials = _sync_shader_param(building_materials, "snow_amount", current_snow_amount)
	if grass_material != null and is_instance_valid(grass_material):
		grass_material.set_shader_parameter("snow_amount", current_snow_amount)

func _load_image_texture_res(res_path: String, is_jpg: bool) -> ImageTexture:
	var bytes := FileAccess.get_file_as_bytes(res_path)
	if bytes.is_empty():
		print("TrailscapeGodot: terrain texture missing at ", res_path)
		return null
	var img := Image.new()
	var err := img.load_jpg_from_buffer(bytes) if is_jpg else img.load_png_from_buffer(bytes)
	if err != OK:
		print("TrailscapeGodot: terrain texture decode failed ", res_path, " err=", err)
		return null
	if img.get_format() != Image.FORMAT_RGBA8:
		img.convert(Image.FORMAT_RGBA8)
	img.generate_mipmaps()
	return ImageTexture.create_from_image(img)

func _load_terrain_assets() -> void:
	fallback_white_tex = ImageTexture.create_from_image(
		Image.create_from_data(2, 2, false, Image.FORMAT_RGBA8, PackedByteArray([
			255, 255, 255, 255, 255, 255, 255, 255,
			255, 255, 255, 255, 255, 255, 255, 255,
		]))
	)
	var specs := {
		"field_albedo": ["res://textures/terrain/field_albedo.jpg", true],
		"field_normal": ["res://textures/terrain/field_normal.png", false],
		"meadow_albedo": ["res://textures/terrain/meadow_albedo.jpg", true],
		"meadow_normal": ["res://textures/terrain/meadow_normal.png", false],
		"forest_albedo": ["res://textures/terrain/forest_albedo.jpg", true],
		"forest_normal": ["res://textures/terrain/forest_normal.png", false],
		"rock_albedo": ["res://textures/terrain/rock_albedo.jpg", true],
		"rock_normal": ["res://textures/terrain/rock_normal.png", false],
	}
	for key in specs.keys():
		var entry: Array = specs[key]
		var tex := _load_image_texture_res(str(entry[0]), bool(entry[1]))
		if tex != null:
			terrain_textures[key] = tex

func _make_terrain_detail_material(orig: StandardMaterial3D, fade: bool = false, gain: float = 1.0, aerial: bool = false) -> Material:
	if terrain_shader == null or terrain_textures.size() < 8:
		orig.roughness = 0.92
		orig.metallic = 0.0
		return orig
	var sh := ShaderMaterial.new()
	sh.shader = verge_fade_shader if fade else terrain_shader
	var has_tex := orig.albedo_texture != null
	sh.set_shader_parameter("has_albedo_tex", has_tex)
	sh.set_shader_parameter("albedo_tex", orig.albedo_texture if has_tex else fallback_white_tex)
	sh.set_shader_parameter("albedo_color", orig.albedo_color)
	sh.set_shader_parameter("gain", gain)
	sh.set_shader_parameter("edge_drop", 0.0125 if fade and gain > 1.0 else 0.0)
	sh.set_shader_parameter("aerial", 1.0 if aerial and has_tex else 0.0)
	for key in terrain_textures.keys():
		sh.set_shader_parameter(key, terrain_textures[key])
	sh.set_shader_parameter("wetness", current_wetness)
	sh.set_shader_parameter("snow_amount", current_snow_amount)
	terrain_materials.append(weakref(sh))
	return sh

func _load_water_shader() -> void:
	water_shader = load("res://shaders/water_surface.gdshader") as Shader
	water_simple_shader = load("res://shaders/water_surface_simple.gdshader") as Shader

func _make_water_material(orig: StandardMaterial3D) -> Material:
	if water_shader == null:
		var fallback := (orig.duplicate() if orig != null else StandardMaterial3D.new()) as StandardMaterial3D
		fallback.roughness = 0.08
		fallback.metallic = 0.32
		fallback.clearcoat_enabled = true
		fallback.clearcoat = 0.85
		fallback.clearcoat_roughness = 0.08
		return fallback
	var sh := ShaderMaterial.new()
	sh.shader = water_shader if vegetation_quality > 0 else water_simple_shader
	sh.set_shader_parameter("sky_top_color", current_sky_top)
	sh.set_shader_parameter("sky_horizon_color", current_sky_horizon)
	sh.set_shader_parameter("wetness", current_wetness)
	sh.set_shader_parameter("snow_amount", current_snow_amount)
	water_materials.append(weakref(sh))
	return sh

func _sync_water_atmosphere() -> void:
	var alive: Array = []
	var shader_now: Shader = water_shader if vegetation_quality > 0 else water_simple_shader
	for wr in water_materials:
		if wr is WeakRef:
			var ref: Variant = (wr as WeakRef).get_ref()
			if ref != null and is_instance_valid(ref) and ref is ShaderMaterial:
				var sm := ref as ShaderMaterial
				if sm.shader != shader_now:
					sm.shader = shader_now
				sm.set_shader_parameter("sky_top_color", current_sky_top)
				sm.set_shader_parameter("sky_horizon_color", current_sky_horizon)
				sm.set_shader_parameter("wetness", current_wetness)
				alive.append(wr)
	water_materials = alive

func _load_building_shader() -> void:
	building_shader = load("res://shaders/building_detail.gdshader") as Shader

func _make_building_material(orig: StandardMaterial3D) -> Material:
	if building_shader == null:
		var sm := orig.duplicate() as StandardMaterial3D
		sm.roughness = 0.84
		sm.metallic = 0.04
		return sm
	var mname := orig.resource_name.to_lower()
	var is_roof := "roof" in mname
	var has_tex := orig.albedo_texture != null
	var sh := ShaderMaterial.new()
	sh.shader = building_shader
	sh.set_shader_parameter("has_albedo_tex", has_tex)
	sh.set_shader_parameter("albedo_tex", orig.albedo_texture if has_tex else fallback_white_tex)
	sh.set_shader_parameter("albedo_color", orig.albedo_color)
	sh.set_shader_parameter("is_roof", is_roof)
	sh.set_shader_parameter("has_atlas_uv", not ("aerial" in mname))
	sh.set_shader_parameter("night_amount", current_building_night)
	sh.set_shader_parameter("snow_amount", current_snow_amount)
	building_materials.append(weakref(sh))
	return sh

func _sync_building_night() -> void:
	var alive: Array = []
	for wr in building_materials:
		if wr is WeakRef:
			var ref: Variant = (wr as WeakRef).get_ref()
			if ref != null and is_instance_valid(ref) and ref is ShaderMaterial:
				(ref as ShaderMaterial).set_shader_parameter("night_amount", current_building_night)
				alive.append(wr)
	building_materials = alive

func _load_tree_library() -> void:
	var bytes := FileAccess.get_file_as_bytes("res://indoor/models/trees.glb")
	if bytes.is_empty():
		print("TrailscapeGodot: trees.glb missing")
		return
	var doc := GLTFDocument.new()
	var state := GLTFState.new()
	if doc.append_from_buffer(bytes, "", state) != OK:
		print("TrailscapeGodot: trees.glb parse failed")
		return
	var root := doc.generate_scene(state)
	if root == null:
		return
	_collect_tree_meshes(root)
	root.free()

func _collect_tree_meshes(node: Node, depth: int = 0) -> void:
	if node == null or not is_instance_valid(node) or depth > 24:
		return
	if node is MeshInstance3D:
		var mi := node as MeshInstance3D
		var n: String = mi.name
		if n.begins_with("x_tree_") and mi.mesh != null:
			var body := n.substr(7)
			var is_near := body.ends_with("_near")
			var is_mid := body.ends_with("_mid")
			if is_near or is_mid:
				var key := body.substr(0, body.length() - (5 if is_near else 4))
				var lod := 1.0 if is_near else -1.0
				var mesh_copy: Mesh = mi.mesh.duplicate()
				for s in range(mesh_copy.get_surface_count()):
					var mat := mesh_copy.surface_get_material(s)
					if mat is StandardMaterial3D:
						var sm := mat as StandardMaterial3D
						var mat_key := "%s|%s" % [sm.resource_name, lod]
						if not tree_library_mats.has(mat_key):
							var mname := sm.resource_name.to_lower()
							if "card" in mname or "leave" in mname or sm.transparency != BaseMaterial3D.TRANSPARENCY_DISABLED:
								tree_library_mats[mat_key] = _make_wind_foliage_material(sm, FOLIAGE_TINT_LIBRARY, true, lod)
							else:
								tree_library_mats[mat_key] = _make_bark_material(sm, lod)
						mesh_copy.surface_set_material(s, tree_library_mats[mat_key])
				if is_near:
					tree_meshes[key] = mesh_copy
				else:
					tree_meshes_mid[key] = mesh_copy
	for c in node.get_children():
		_collect_tree_meshes(c, depth + 1)

func _enhance_tile_materials(node: Node, depth: int = 0) -> void:
	if node == null or not is_instance_valid(node) or depth > 24:
		return
	if node is MeshInstance3D:
		var mi := node as MeshInstance3D
		var nlow := mi.name.to_lower()
		var mesh := mi.mesh
		if mesh != null:
			if "terrain" in nlow or "route" in nlow or "road" in nlow or "water" in nlow:
				mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
			else:
				mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_ON

			for s in range(mesh.get_surface_count()):
				var mat := mesh.surface_get_material(s)
				if mat == null:
					if "water" in nlow:
						mi.set_surface_override_material(s, _make_water_material(null))
					continue
				if not (mat is StandardMaterial3D):
					continue
				var sm := mat as StandardMaterial3D
				var mname := sm.resource_name.to_lower()
				sm.texture_filter = BaseMaterial3D.TEXTURE_FILTER_LINEAR_WITH_MIPMAPS_ANISOTROPIC

				if mname == "mat_water" or "water" in mname or "water" in nlow:
					mi.set_surface_override_material(s, _make_water_material(sm))
				elif "tree_cards" in mname:
					mi.set_surface_override_material(s, _make_wind_foliage_material(sm, FOLIAGE_TINT_BAKED))
				elif "tree_leaves" in mname:
					mi.set_surface_override_material(s, _make_wind_foliage_material(sm, FOLIAGE_TINT_BLOB, false))
				elif mname == "mat_tree_trunk":
					mi.set_surface_override_material(s, _make_bark_material(sm, 0.0))
				elif mname == "x_mat_route_fringe":
					mi.set_surface_override_material(s, _make_terrain_detail_material(sm, true, 1.9))
				elif mname.begins_with("x_mat_route_verge_"):
					mi.set_surface_override_material(s, _make_terrain_detail_material(sm, "_fade" in mname))
				elif mname == "mat_terrain" or ("terrain" in nlow and mname.is_empty()):
					mi.set_surface_override_material(s, _make_terrain_detail_material(sm, false, 1.0, true))
				elif mname == "mat_building_wall" or mname == "mat_building_roof" or mname == "x_mat_roof_aerial" or "building" in mname or "roof" in mname or ("building" in nlow and mname.is_empty()):
					mi.set_surface_override_material(s, _make_building_material(sm))
				elif mname.begins_with("mat_route_") or mname.begins_with("x_mat_road_"):
					if not mname.ends_with("_edge"):
						mi.set_surface_override_material(s, _make_road_detail_material(sm, mname))
					else:
						mi.set_surface_override_material(s, _make_matte_material(sm, mname))
				else:
					mi.set_surface_override_material(s, _make_matte_material(sm, mname))

	for c in node.get_children():
		_enhance_tile_materials(c, depth + 1)

func _upgrade_tile_trees(tile_root: Node3D) -> void:
	if tile_root == null or not is_instance_valid(tile_root) or tree_meshes.is_empty():
		return
	var baked_bins: Dictionary = {}
	var tree_markers: Array = []
	_scan_tile_tree_nodes(tile_root, baked_bins, tree_markers, 0)
	if baked_bins.is_empty() or tree_markers.is_empty():
		return

	var groups: Dictionary = {}
	var covered_bins: Dictionary = {}
	var skipped_bins: Dictionary = {}

	for marker in tree_markers:
		if marker == null or not is_instance_valid(marker) or not (marker is Node3D):
			continue
		var mnode := marker as Node3D
		var parts := mnode.name.substr(8).split("_")
		if parts.size() < 3:
			continue
		var bin_str: String = parts[parts.size() - 1]
		if not baked_bins.has(bin_str):
			continue
		var kind_var := parts[0] + "_" + parts[1]
		if not tree_meshes.has(kind_var):
			skipped_bins[bin_str] = true
			continue
		var gkey := kind_var + "|" + bin_str
		if not groups.has(gkey):
			groups[gkey] = []
		groups[gkey].append(mnode.transform)
		covered_bins[bin_str] = true

	var spawned_any := false
	for gkey in groups.keys():
		var xforms: Array = groups[gkey]
		var kind_var: String = str(gkey).get_slice("|", 0)
		# Nahstufe (rund 5000 Dreiecke) nur im Umkreis, dahinter die mittlere (rund 700).
		# Der Shader rastert im Ring dazwischen beide ineinander.
		for near in [true, false]:
			var tree_mesh_raw: Variant = tree_meshes.get(kind_var) if near else tree_meshes_mid.get(kind_var)
			if tree_mesh_raw == null or not (tree_mesh_raw is Mesh):
				continue
			var mm := MultiMesh.new()
			mm.transform_format = MultiMesh.TRANSFORM_3D
			mm.mesh = tree_mesh_raw as Mesh
			mm.instance_count = xforms.size()
			var center := Vector3.ZERO
			for i in range(xforms.size()):
				center += (xforms[i] as Transform3D).origin
			center /= float(xforms.size())
			var reach := 12.0
			for i in range(xforms.size()):
				var xf: Transform3D = xforms[i]
				reach = maxf(reach, xf.origin.distance_to(center) + 12.0)
				xf.origin -= center
				mm.set_instance_transform(i, xf)
			var mmi := MultiMeshInstance3D.new()
			mmi.multimesh = mm
			mmi.position = center
			mmi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_ON
			if near:
				mmi.visibility_range_end = TREE_LOD_NEAR_M + reach
			else:
				mmi.visibility_range_begin = maxf(TREE_LOD_NEAR_M - 12.0 - reach, 0.0)
			tile_root.add_child(mmi)
			spawned_any = true

	if spawned_any:
		for bin_str in covered_bins.keys():
			if not skipped_bins.has(bin_str) and baked_bins.has(bin_str):
				var bnode_raw: Variant = baked_bins[bin_str]
				if bnode_raw != null and is_instance_valid(bnode_raw) and bnode_raw is Node3D:
					(bnode_raw as Node3D).visible = false

func _scan_tile_tree_nodes(node: Node, baked_bins: Dictionary, tree_markers: Array, depth: int = 0) -> void:
	if node == null or not is_instance_valid(node) or depth > 24:
		return
	if node is Node3D:
		var n: String = node.name
		if n.begins_with("x_trees_bin_"):
			baked_bins[n.substr(12)] = node
		elif n.begins_with("x_treei_"):
			tree_markers.append(node)
	for c in node.get_children():
		_scan_tile_tree_nodes(c, baked_bins, tree_markers, depth + 1)

# ==============================================================================
# Real 3D Cyclist & Bike Models + Handlebar Cockpit
# ==============================================================================

func _setup_rider_actor(parent: Node3D, res_path: String, translucent: bool, kit_colors: Dictionary) -> Dictionary:
	var actor := {
		"root": parent,
		"is_glb": false,
		"anim": null,
		"wheel_f": null,
		"wheel_r": null,
		"mats": {},
		"surface_slots": [],
		"crank": 0.0,
		"wheel": 0.0,
	}
	var bytes := FileAccess.get_file_as_bytes(res_path)
	if not bytes.is_empty():
		var doc := GLTFDocument.new()
		var state := GLTFState.new()
		if doc.append_from_buffer(bytes, "", state) == OK:
			var model := doc.generate_scene(state)
			if model is Node3D:
				parent.add_child(model)
				actor["is_glb"] = true
				actor["model"] = model
				var mats: Dictionary = {}
				var surface_slots: Array = []
				_prepare_rider_materials(model, mats, surface_slots, translucent)
				actor["mats"] = mats
				actor["surface_slots"] = surface_slots
				actor["anim"] = _find_animation_player(model)
				actor["wheel_f"] = _find_node_by_name(model, "x_wheel_front")
				actor["wheel_r"] = _find_node_by_name(model, "x_wheel_rear")
				var ap: AnimationPlayer = actor["anim"]
				if ap != null and ap.has_animation("pedal"):
					ap.play("pedal")
					ap.pause()
					ap.seek(0.0, true)
				if not kit_colors.is_empty():
					_apply_avatar_colors(actor, kit_colors)
				return actor

	var fallback_color := Color(0.24, 0.90, 1.0) if translucent else Color(0.98, 0.42, 0.08)
	_build_fallback_rider(parent, fallback_color, translucent)
	return actor

func _make_ghost_hologram_material() -> Material:
	if ghost_shader != null:
		var sh := ShaderMaterial.new()
		sh.shader = ghost_shader
		sh.set_shader_parameter("core_color", Color(0.40, 0.86, 0.98))
		sh.set_shader_parameter("rim_color", Color(0.16, 0.95, 1.0))
		sh.set_shader_parameter("base_alpha", 0.32)
		sh.set_shader_parameter("rim_alpha_boost", 0.50)
		sh.set_shader_parameter("rim_power", 2.5)
		sh.set_shader_parameter("base_emit", 0.22)
		sh.set_shader_parameter("rim_emit", 1.25)
		return sh
	var sm := StandardMaterial3D.new()
	sm.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	sm.albedo_color = Color(0.42, 0.90, 1.0, 0.42)
	sm.roughness = 0.28
	sm.rim_enabled = true
	sm.rim = 0.90
	sm.rim_tint = 0.95
	sm.emission_enabled = true
	sm.emission = Color(0.18, 0.88, 1.0)
	sm.emission_energy_multiplier = 0.72
	return sm

func _prepare_rider_materials(node: Node, mats: Dictionary, surface_slots: Array, translucent: bool, depth: int = 0) -> void:
	if node == null or not is_instance_valid(node) or depth > 24:
		return
	if node is MeshInstance3D:
		var mi := node as MeshInstance3D
		mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF if translucent else GeometryInstance3D.SHADOW_CASTING_SETTING_ON
		var mesh := mi.mesh
		if mesh != null:
			for s in range(mesh.get_surface_count()):
				var orig := mesh.surface_get_material(s)
				if orig is StandardMaterial3D:
					var mname: String = orig.resource_name
					var override_mat: Material
					if translucent:
						override_mat = _make_ghost_hologram_material()
					else:
						var sm := (orig as StandardMaterial3D).duplicate() as StandardMaterial3D
						match mname:
							"x_mat_frame", "x_mat_frame_accent", "x_mat_bike":
								sm.metallic = 0.42
								sm.roughness = 0.28
								sm.clearcoat_enabled = true
								sm.clearcoat = 0.65
							"x_mat_helmet":
								sm.roughness = 0.24
								sm.clearcoat_enabled = true
								sm.clearcoat = 0.55
							"x_mat_gear":
								sm.metallic = 0.82
								sm.roughness = 0.28
							"x_mat_tire":
								sm.roughness = 0.90
							"x_mat_skin":
								sm.roughness = 0.68
							_:
								sm.roughness = 0.78
						override_mat = sm
						surface_slots.append({
							"mesh": mi,
							"surface": s,
							"zone": mname,
							"std": sm,
							"sh": null,
						})
					mi.set_surface_override_material(s, override_mat)
					if not mats.has(mname):
						mats[mname] = []
					mats[mname].append(override_mat)
	for c in node.get_children():
		_prepare_rider_materials(c, mats, surface_slots, translucent, depth + 1)

func _apply_avatar_colors(actor: Dictionary, colors: Dictionary) -> void:
	var mats: Dictionary = actor.get("mats", {})
	if mats.is_empty():
		return
	for mname in colors.keys():
		if not mats.has(mname):
			continue
		var rgb = colors[mname]
		if typeof(rgb) == TYPE_ARRAY and rgb.size() >= 3:
			var col := Color(float(rgb[0]), float(rgb[1]), float(rgb[2]), 1.0)
			for m in mats[mname]:
				if m != null and is_instance_valid(m) and m is StandardMaterial3D:
					(m as StandardMaterial3D).albedo_color = col

func _parse_color_array(cols: Dictionary, key: String, fallback: Color) -> Color:
	var arr = cols.get(key, null)
	if typeof(arr) == TYPE_ARRAY and arr.size() >= 3:
		return Color(float(arr[0]), float(arr[1]), float(arr[2]), 1.0)
	return fallback

func _parse_hex_color(hex_val: Variant, fallback: Color) -> Color:
	if typeof(hex_val) == TYPE_STRING:
		var s := str(hex_val).strip_edges()
		if s.is_valid_html_color():
			return Color.html(s)
	return fallback

func _ensure_slot_shader_mat(slot: Dictionary) -> ShaderMaterial:
	var existing = slot.get("sh", null)
	if existing != null and is_instance_valid(existing) and existing is ShaderMaterial:
		return existing as ShaderMaterial
	if gear_livery_shader == null:
		return null
	var sh := ShaderMaterial.new()
	sh.shader = gear_livery_shader
	slot["sh"] = sh
	return sh

func _apply_livery_to_slot(
	slot: Dictionary,
	use_shader: bool,
	base_col: Color,
	accent_col: Color,
	tertiary_col: Color,
	pattern_type: int,
	rough_val: float,
	metal_val: float,
	clearcoat_val: float,
	pattern_scale: float,
) -> void:
	var mi_raw: Variant = slot.get("mesh", null)
	if mi_raw == null or not is_instance_valid(mi_raw) or not (mi_raw is MeshInstance3D):
		return
	var mi: MeshInstance3D = mi_raw as MeshInstance3D
	var s_idx := int(slot.get("surface", 0))
	var std_raw: Variant = slot.get("std", null)
	var std_mat: StandardMaterial3D = (std_raw as StandardMaterial3D) if (std_raw != null and is_instance_valid(std_raw) and std_raw is StandardMaterial3D) else null
	if use_shader and gear_livery_shader != null:
		var sh := _ensure_slot_shader_mat(slot)
		if sh != null and is_instance_valid(sh):
			sh.set_shader_parameter("base_color", base_col)
			sh.set_shader_parameter("accent_color", accent_col)
			sh.set_shader_parameter("tertiary_color", tertiary_col)
			sh.set_shader_parameter("pattern_type", pattern_type)
			sh.set_shader_parameter("roughness_val", rough_val)
			sh.set_shader_parameter("metallic_val", metal_val)
			sh.set_shader_parameter("clearcoat_val", clearcoat_val)
			sh.set_shader_parameter("pattern_scale", pattern_scale)
			sh.set_shader_parameter("tron_glow", 0.0)
			mi.set_surface_override_material(s_idx, sh)
			return
	if std_mat != null:
		mi.set_surface_override_material(s_idx, std_mat)

func _apply_avatar_appearance(actor: Dictionary, payload: Dictionary) -> void:
	var cols: Dictionary = {}
	var raw_cols = payload.get("colors", {})
	if typeof(raw_cols) == TYPE_DICTIONARY:
		cols = raw_cols
		_apply_avatar_colors(actor, cols)

	var frame_base := _parse_color_array(cols, "x_mat_frame", Color(0.12, 0.38, 0.45))
	var frame_accent_default := _parse_color_array(cols, "x_mat_frame_accent", Color(0.95, 0.93, 0.91))
	var frame_accent := _parse_hex_color(payload.get("frameAccentHex", ""), frame_accent_default)
	var frame_tertiary := _parse_hex_color(payload.get("frameTertiaryHex", ""), Color(0.70, 0.34, 0.22))
	var frame_pattern_str := str(payload.get("framePattern", "solid"))
	var frame_pattern_type := int(payload.get("framePatternType", _frame_pattern_to_type(frame_pattern_str)))

	var jersey_base := _parse_color_array(cols, "x_mat_jersey_low", Color(0.85, 0.26, 0.17))
	var jersey_accent_default := _parse_color_array(cols, "x_mat_jersey_band", Color(0.95, 0.93, 0.91))
	var jersey_accent := _parse_hex_color(payload.get("jerseyAccentHex", ""), jersey_accent_default)
	var jersey_tertiary := _parse_hex_color(payload.get("jerseyTertiaryHex", ""), Color(0.70, 0.34, 0.22))
	var jersey_pattern_str := str(payload.get("jerseyPattern", "band"))
	var jersey_pattern_type := int(payload.get("jerseyPatternType", _jersey_pattern_to_type(jersey_pattern_str)))

	var helmet_col := _parse_color_array(cols, "x_mat_helmet", Color(0.94, 0.93, 0.91))
	if gear_helmet_mat != null and is_instance_valid(gear_helmet_mat):
		gear_helmet_mat.albedo_color = helmet_col.clamp(Color.BLACK, Color(0.92, 0.92, 0.92))
	if gear_bottle_cap_mat != null and is_instance_valid(gear_bottle_cap_mat):
		gear_bottle_cap_mat.albedo_color = frame_accent.clamp(Color.BLACK, Color(0.92, 0.92, 0.92))
	if gear_bag_trim_mat != null and is_instance_valid(gear_bag_trim_mat):
		gear_bag_trim_mat.albedo_color = frame_accent.clamp(Color.BLACK, Color(0.92, 0.92, 0.92))

	var slots: Array = actor.get("surface_slots", [])
	for item in slots:
		var slot: Dictionary = item
		var zone: String = str(slot.get("zone", ""))
		match zone:
			"x_mat_frame":
				var use_f := (frame_pattern_type > 0)
				var f_rough := 0.34 if frame_pattern_type == 1 else (0.30 if frame_pattern_type == 4 else 0.26)
				var f_metal := 0.16 if frame_pattern_type == 1 else (0.24 if frame_pattern_type == 4 else 0.38)
				_apply_livery_to_slot(slot, use_f, frame_base, frame_accent, frame_tertiary, frame_pattern_type, f_rough, f_metal, 0.62, 5.8)
			"x_mat_frame_accent":
				var use_fa := (frame_pattern_type == 3)
				_apply_livery_to_slot(slot, use_fa, frame_base, frame_accent, frame_tertiary, frame_pattern_type, 0.26, 0.38, 0.62, 5.8)
			"x_mat_jersey_low", "x_mat_jersey_mid", "x_mat_jersey_band", "x_mat_jersey_up", "x_mat_jersey_yoke", "x_mat_jersey_side":
				var use_j := (jersey_pattern_type > 0)
				_apply_livery_to_slot(slot, use_j, jersey_base, jersey_accent, jersey_tertiary, jersey_pattern_type, 0.78, 0.0, 0.0, 7.2)

	_apply_gear_attachments(payload)

func _frame_pattern_to_type(p: String) -> int:
	match p:
		"terra_camo":
			return 1
		"racing_stripes":
			return 2
		"two_tone_fade":
			return 3
		"carbon_weave":
			return 4
		_:
			return 0

func _jersey_pattern_to_type(p: String) -> int:
	match p:
		"terra_camo":
			return 1
		"pro_stripe":
			return 2
		"diagonal_block":
			return 5
		"hi_vis_reflex":
			return 6
		_:
			return 0

func _build_player_gear_attachments(actor: Dictionary) -> void:
	if gear_attachments_root != null and is_instance_valid(gear_attachments_root):
		return
	var model_node: Node3D = actor.get("model", actor.get("root", player_rig)) as Node3D
	if model_node == null:
		return

	gear_attachments_root = Node3D.new()
	gear_attachments_root.name = "gear_attachments_root"
	model_node.add_child(gear_attachments_root)
	gear_nodes.clear()

	# Shared materials for procedural 3D gear
	gear_helmet_mat = StandardMaterial3D.new()
	gear_helmet_mat.albedo_color = Color(0.90, 0.89, 0.87)
	gear_helmet_mat.roughness = 0.26
	gear_helmet_mat.clearcoat_enabled = true
	gear_helmet_mat.clearcoat = 0.55

	var mat_ripstop := StandardMaterial3D.new()
	mat_ripstop.albedo_color = Color(0.13, 0.14, 0.16)
	mat_ripstop.roughness = 0.86

	gear_bag_trim_mat = StandardMaterial3D.new()
	gear_bag_trim_mat.albedo_color = Color(0.37, 0.82, 0.77)
	gear_bag_trim_mat.roughness = 0.62

	var mat_carbon := StandardMaterial3D.new()
	mat_carbon.albedo_color = Color(0.11, 0.12, 0.14)
	mat_carbon.roughness = 0.28
	mat_carbon.metallic = 0.24
	mat_carbon.clearcoat_enabled = true
	mat_carbon.clearcoat = 0.45

	var mat_tanwall := StandardMaterial3D.new()
	mat_tanwall.albedo_color = Color(0.70, 0.55, 0.36)
	mat_tanwall.roughness = 0.88

	var mat_rubber := StandardMaterial3D.new()
	mat_rubber.albedo_color = Color(0.11, 0.115, 0.125)
	mat_rubber.roughness = 0.88

	var mat_fender := StandardMaterial3D.new()
	mat_fender.albedo_color = Color(0.14, 0.15, 0.17)
	mat_fender.roughness = 0.42
	mat_fender.metallic = 0.18

	var mat_bottle := StandardMaterial3D.new()
	mat_bottle.albedo_color = Color(0.84, 0.87, 0.89)
	mat_bottle.roughness = 0.38

	gear_bottle_cap_mat = StandardMaterial3D.new()
	gear_bottle_cap_mat.albedo_color = Color(0.37, 0.82, 0.77)
	gear_bottle_cap_mat.roughness = 0.36

	gear_radar_led_mat = StandardMaterial3D.new()
	gear_radar_led_mat.albedo_color = Color(0.92, 0.12, 0.10)
	gear_radar_led_mat.emission_enabled = true
	gear_radar_led_mat.emission = Color(1.0, 0.14, 0.10)
	gear_radar_led_mat.emission_energy_multiplier = 2.4

	# 1. Helmet attachments (parented to x_body head frame so they sway with rider)
	var body_node := _find_node_by_name(model_node, "x_body")
	var helmet_parent: Node3D = body_node if body_node != null else gear_attachments_root
	var head_anchor := Node3D.new()
	head_anchor.name = "helmet_attachments"
	if body_node != null:
		head_anchor.position = Vector3(0.0, 0.612, 0.542)
	else:
		head_anchor.position = Vector3(0.0, 1.592, 0.232)
	head_anchor.rotation = Vector3(deg_to_rad(14.0), 0.0, 0.0)
	helmet_parent.add_child(head_anchor)

	var aero_tail := Node3D.new()
	aero_tail.visible = false
	var tail_mesh := MeshInstance3D.new()
	var tail_cap := CapsuleMesh.new()
	tail_cap.radius = 0.055
	tail_cap.height = 0.16
	tail_mesh.mesh = tail_cap
	tail_mesh.material_override = gear_helmet_mat
	tail_mesh.position = Vector3(0.0, 0.048, -0.135)
	tail_mesh.rotation_degrees = Vector3(82.0, 0.0, 0.0)
	tail_mesh.scale = Vector3(1.18, 1.0, 0.74)
	aero_tail.add_child(tail_mesh)
	var tail_fin := MeshInstance3D.new()
	var fin_box := BoxMesh.new()
	fin_box.size = Vector3(0.016, 0.042, 0.105)
	tail_fin.mesh = fin_box
	tail_fin.material_override = mat_carbon
	tail_fin.position = Vector3(0.0, 0.068, -0.145)
	tail_fin.rotation_degrees = Vector3(-10.0, 0.0, 0.0)
	aero_tail.add_child(tail_fin)
	head_anchor.add_child(aero_tail)
	gear_nodes["helmet_aero_tail"] = aero_tail

	var trail_visor := Node3D.new()
	trail_visor.visible = false
	var peak := MeshInstance3D.new()
	var peak_cyl := CylinderMesh.new()
	peak_cyl.top_radius = 0.095
	peak_cyl.bottom_radius = 0.108
	peak_cyl.height = 0.012
	peak.mesh = peak_cyl
	peak.material_override = gear_helmet_mat
	peak.position = Vector3(0.0, 0.036, 0.125)
	peak.rotation_degrees = Vector3(14.0, 0.0, 0.0)
	peak.scale = Vector3(1.0, 1.0, 0.72)
	trail_visor.add_child(peak)
	var peak_rim := MeshInstance3D.new()
	var rim_box := BoxMesh.new()
	rim_box.size = Vector3(0.145, 0.008, 0.022)
	peak_rim.mesh = rim_box
	peak_rim.material_override = mat_carbon
	peak_rim.position = Vector3(0.0, 0.029, 0.184)
	peak_rim.rotation_degrees = Vector3(14.0, 0.0, 0.0)
	trail_visor.add_child(peak_rim)
	head_anchor.add_child(trail_visor)
	gear_nodes["helmet_trail_visor"] = trail_visor

	# 2. Wheel style overlays (attached directly inside wheel_f & wheel_r so they spin cleanly)
	var wheel_road_nodes: Array = []
	var wheel_aero_nodes: Array = []
	var wheel_tan_nodes: Array = []
	var wheel_knobby_nodes: Array = []
	for w_node in [actor.get("wheel_f", null), actor.get("wheel_r", null)]:
		if not (w_node is Node3D):
			continue
		var wn := w_node as Node3D

		var road_sw := _make_wheel_torus_node(0.310, 0.334, 1.78, mat_rubber)
		road_sw.visible = false
		wn.add_child(road_sw)
		wheel_road_nodes.append(road_sw)

		var aero_group := Node3D.new()
		aero_group.visible = false
		aero_group.add_child(_make_wheel_torus_node(0.310, 0.334, 1.78, mat_rubber))
		aero_group.add_child(_make_wheel_torus_node(0.252, 0.312, 0.46, mat_carbon))
		wn.add_child(aero_group)
		wheel_aero_nodes.append(aero_group)

		var tan_sw := _make_wheel_torus_node(0.310, 0.333, 1.82, mat_tanwall)
		tan_sw.visible = false
		wn.add_child(tan_sw)
		wheel_tan_nodes.append(tan_sw)

		var knobby_group := Node3D.new()
		knobby_group.visible = false
		knobby_group.add_child(_make_wheel_torus_node(0.308, 0.346, 1.32, mat_rubber))
		var knob_mesh := BoxMesh.new()
		knob_mesh.size = Vector3(0.044, 0.011, 0.025)
		for k in range(24):
			var ang := TAU * float(k) / 24.0
			var lug := MeshInstance3D.new()
			lug.mesh = knob_mesh
			lug.material_override = mat_rubber
			lug.position = Vector3(0.0, 0.349 * cos(ang), 0.349 * sin(ang))
			lug.rotation.x = ang
			knobby_group.add_child(lug)
		wn.add_child(knobby_group)
		wheel_knobby_nodes.append(knobby_group)

	gear_nodes["wheel_road"] = wheel_road_nodes
	gear_nodes["wheel_aero"] = wheel_aero_nodes
	gear_nodes["wheel_tanwall"] = wheel_tan_nodes
	gear_nodes["wheel_knobby"] = wheel_knobby_nodes

	# 3. Frame Bag (sleek ripstop pack tucked cleanly inside main triangle under top tube)
	var frame_bag := Node3D.new()
	frame_bag.visible = false
	var bag_main := MeshInstance3D.new()
	var bm_box := BoxMesh.new()
	bm_box.size = Vector3(0.052, 0.095, 0.435)
	bag_main.mesh = bm_box
	bag_main.material_override = mat_ripstop
	bag_main.position = Vector3(0.0, 0.720, 0.055)
	bag_main.rotation_degrees = Vector3(-9.8, 0.0, 0.0)
	frame_bag.add_child(bag_main)
	var bag_front := MeshInstance3D.new()
	var bf_box := BoxMesh.new()
	bf_box.size = Vector3(0.050, 0.135, 0.185)
	bag_front.mesh = bf_box
	bag_front.material_override = mat_ripstop
	bag_front.position = Vector3(0.0, 0.704, 0.175)
	bag_front.rotation_degrees = Vector3(-9.8, 0.0, 0.0)
	frame_bag.add_child(bag_front)
	var bag_zip := MeshInstance3D.new()
	var bz_box := BoxMesh.new()
	bz_box.size = Vector3(0.055, 0.008, 0.405)
	bag_zip.mesh = bz_box
	bag_zip.material_override = gear_bag_trim_mat
	bag_zip.position = Vector3(0.0, 0.738, 0.055)
	bag_zip.rotation_degrees = Vector3(-9.8, 0.0, 0.0)
	frame_bag.add_child(bag_zip)
	for strap_z in [-0.12, 0.06, 0.22]:
		var strap := MeshInstance3D.new()
		var sm_box := BoxMesh.new()
		sm_box.size = Vector3(0.058, 0.044, 0.018)
		strap.mesh = sm_box
		strap.material_override = mat_carbon
		strap.position = Vector3(0.0, 0.768 + strap_z * 0.17, strap_z)
		frame_bag.add_child(strap)
	gear_attachments_root.add_child(frame_bag)
	gear_nodes["frame_bag"] = frame_bag

	# 4. Saddle Bag (compact pack tucked behind saddle rails)
	var saddle_bag := Node3D.new()
	saddle_bag.visible = false
	var sb_body := MeshInstance3D.new()
	var sb_box := BoxMesh.new()
	sb_box.size = Vector3(0.076, 0.068, 0.132)
	sb_body.mesh = sb_box
	sb_body.material_override = mat_ripstop
	sb_body.position = Vector3(0.0, 0.908, -0.390)
	sb_body.rotation_degrees = Vector3(-16.0, 0.0, 0.0)
	saddle_bag.add_child(sb_body)
	var sb_strap := MeshInstance3D.new()
	var sb_st := BoxMesh.new()
	sb_st.size = Vector3(0.080, 0.018, 0.022)
	sb_strap.mesh = sb_st
	sb_strap.material_override = gear_bag_trim_mat
	sb_strap.position = Vector3(0.0, 0.908, -0.452)
	saddle_bag.add_child(sb_strap)
	gear_attachments_root.add_child(saddle_bag)
	gear_nodes["saddle_bag"] = saddle_bag

	# 5. Dual Bottles (seat-tube bottle & cage + matching accent cap on down-tube bottle)
	var dual_bottles := Node3D.new()
	dual_bottles.visible = false
	var seat_dir := Vector3(0.0, sin(deg_to_rad(73.5)), -cos(deg_to_rad(73.5)))
	var seat_inward := Vector3(0.0, cos(deg_to_rad(73.5)), sin(deg_to_rad(73.5)))
	var seat_bottle_pos := Vector3(0.0, 0.28, -0.091) + seat_dir * 0.235 + seat_inward * 0.064
	var sb_holder := Node3D.new()
	sb_holder.position = seat_bottle_pos
	sb_holder.rotation_degrees = Vector3(-16.5, 0.0, 0.0)
	var bot_cyl := MeshInstance3D.new()
	var bc_mesh := CylinderMesh.new()
	bc_mesh.top_radius = 0.0355
	bc_mesh.bottom_radius = 0.0345
	bc_mesh.height = 0.150
	bot_cyl.mesh = bc_mesh
	bot_cyl.material_override = mat_bottle
	sb_holder.add_child(bot_cyl)
	var bot_cap := MeshInstance3D.new()
	var bcap_mesh := CylinderMesh.new()
	bcap_mesh.top_radius = 0.022
	bcap_mesh.bottom_radius = 0.031
	bcap_mesh.height = 0.036
	bot_cap.mesh = bcap_mesh
	bot_cap.material_override = gear_bottle_cap_mat
	bot_cap.position = Vector3(0.0, 0.090, 0.0)
	sb_holder.add_child(bot_cap)
	var cage_back := MeshInstance3D.new()
	var cb_mesh := BoxMesh.new()
	cb_mesh.size = Vector3(0.018, 0.130, 0.010)
	cage_back.mesh = cb_mesh
	cage_back.material_override = mat_carbon
	cage_back.position = Vector3(0.0, -0.010, -0.038)
	sb_holder.add_child(cage_back)
	dual_bottles.add_child(sb_holder)
	# Matching accent cap on existing down-tube bottle
	var dt_dir := (Vector3(0.0, 0.748, 0.334) - Vector3(0.0, 0.28, -0.091)).normalized()
	var dt_in := Vector3(0.0, dt_dir.z, -dt_dir.y).normalized()
	var dt_cap := MeshInstance3D.new()
	dt_cap.mesh = bcap_mesh
	dt_cap.material_override = gear_bottle_cap_mat
	dt_cap.position = Vector3(0.0, 0.28, -0.091) + dt_dir * 0.345 + dt_in * 0.071
	dt_cap.rotation_degrees = Vector3(42.0, 0.0, 0.0)
	dual_bottles.add_child(dt_cap)
	gear_attachments_root.add_child(dual_bottles)
	gear_nodes["dual_bottles"] = dual_bottles

	# 6. Aero Bars (twin forward extensions + forearm arm-rest pads on handlebar)
	var aero_bars := Node3D.new()
	aero_bars.visible = false
	for side in [-1.0, 1.0]:
		var pad := MeshInstance3D.new()
		var pad_box := BoxMesh.new()
		pad_box.size = Vector3(0.068, 0.022, 0.088)
		pad.mesh = pad_box
		pad.material_override = mat_ripstop
		pad.position = Vector3(side * 0.090, 0.935, 0.398)
		aero_bars.add_child(pad)

		var ext := MeshInstance3D.new()
		var ext_cyl := CylinderMesh.new()
		ext_cyl.top_radius = 0.011
		ext_cyl.bottom_radius = 0.011
		ext_cyl.height = 0.26
		ext.mesh = ext_cyl
		ext.material_override = mat_carbon
		ext.position = Vector3(side * 0.084, 0.955, 0.520)
		ext.rotation_degrees = Vector3(76.0, 0.0, 0.0)
		aero_bars.add_child(ext)

		var tip := MeshInstance3D.new()
		var tip_cyl := CylinderMesh.new()
		tip_cyl.top_radius = 0.011
		tip_cyl.bottom_radius = 0.011
		tip_cyl.height = 0.085
		tip.mesh = tip_cyl
		tip.material_override = mat_carbon
		tip.position = Vector3(side * 0.084, 1.008, 0.665)
		tip.rotation_degrees = Vector3(36.0, 0.0, 0.0)
		aero_bars.add_child(tip)
	gear_attachments_root.add_child(aero_bars)
	gear_nodes["aero_bars"] = aero_bars

	# 7. Rear Radar Light (seatpost unit with pulsing emissive red LED)
	var radar := Node3D.new()
	radar.visible = false
	var radar_body := MeshInstance3D.new()
	var rb_box := BoxMesh.new()
	rb_box.size = Vector3(0.036, 0.078, 0.026)
	radar_body.mesh = rb_box
	radar_body.material_override = mat_carbon
	radar_body.position = Vector3(0.0, 0.818, -0.278)
	radar_body.rotation_degrees = Vector3(-16.5, 0.0, 0.0)
	radar.add_child(radar_body)
	var radar_led := MeshInstance3D.new()
	var rl_box := BoxMesh.new()
	rl_box.size = Vector3(0.020, 0.056, 0.008)
	radar_led.mesh = rl_box
	radar_led.material_override = gear_radar_led_mat
	radar_led.position = Vector3(0.0, 0.816, -0.292)
	radar_led.rotation_degrees = Vector3(-16.5, 0.0, 0.0)
	radar.add_child(radar_led)
	gear_attachments_root.add_child(radar)
	gear_nodes["radar_light"] = radar

	# 8. Mudguards (curved front & rear fenders over the 0.35014m wheels)
	var mudguards := Node3D.new()
	mudguards.visible = false
	var wheel_r := 0.35014
	var fender_r := wheel_r + 0.020
	var fender_seg_mesh := BoxMesh.new()
	fender_seg_mesh.size = Vector3(0.056, 0.006, 0.068)
	_build_fender_arc(mudguards, Vector3(0.0, wheel_r, -0.51), fender_r, -8.0, 162.0, 18, 16.0, fender_seg_mesh, mat_fender, mat_carbon)
	_build_fender_arc(mudguards, Vector3(0.0, wheel_r, 0.51), fender_r, 22.0, 148.0, 14, 28.0, fender_seg_mesh, mat_fender, mat_carbon)
	gear_attachments_root.add_child(mudguards)
	gear_nodes["mudguards"] = mudguards

func _make_wheel_torus_node(r_in: float, r_out: float, axial_scale: float, mat: Material) -> MeshInstance3D:
	var mi := MeshInstance3D.new()
	var tm := TorusMesh.new()
	tm.inner_radius = r_in
	tm.outer_radius = r_out
	tm.rings = 40
	tm.ring_segments = 14
	mi.mesh = tm
	mi.material_override = mat
	mi.rotation_degrees = Vector3(0.0, 0.0, 90.0)
	mi.scale = Vector3(1.0, axial_scale, 1.0)
	return mi

func _build_fender_arc(
	parent: Node3D,
	axle: Vector3,
	radius: float,
	start_deg: float,
	end_deg: float,
	steps: int,
	stay_deg: float,
	seg_mesh: BoxMesh,
	mat_fender: Material,
	mat_stay: Material,
) -> void:
	for i in range(steps):
		var t := (float(i) + 0.5) / float(steps)
		var deg := lerpf(start_deg, end_deg, t)
		var rad := deg_to_rad(deg)
		var seg := MeshInstance3D.new()
		seg.mesh = seg_mesh
		seg.material_override = mat_fender
		seg.position = axle + Vector3(0.0, radius * sin(rad), -radius * cos(rad))
		seg.rotation.x = rad - PI * 0.5
		parent.add_child(seg)
	# Fender stays connecting lower fender arc back to axle dropouts
	var stay_rad := deg_to_rad(stay_deg)
	var stay_pt := axle + Vector3(0.0, radius * sin(stay_rad), -radius * cos(stay_rad))
	for side in [-1.0, 1.0]:
		var p_a := axle + Vector3(side * 0.062, 0.0, 0.0)
		var p_b := stay_pt + Vector3(side * 0.025, 0.0, 0.0)
		var diff := p_b - p_a
		var dist := diff.length()
		if dist > 0.02:
			var stay := MeshInstance3D.new()
			var sc := CylinderMesh.new()
			sc.top_radius = 0.0025
			sc.bottom_radius = 0.0025
			sc.height = dist
			stay.mesh = sc
			stay.material_override = mat_stay
			stay.position = (p_a + p_b) * 0.5
			var up_dir := diff / dist
			var ref := Vector3.RIGHT if absf(up_dir.z) > 0.9 else Vector3.FORWARD
			var x_axis := ref.cross(up_dir).normalized()
			var z_axis := x_axis.cross(up_dir).normalized()
			stay.basis = Basis(x_axis, up_dir, z_axis)
			parent.add_child(stay)

func _apply_gear_attachments(payload: Dictionary) -> void:
	if gear_nodes.is_empty():
		return

	var h_style := str(payload.get("helmetStyle", "road"))
	var aero_tail: Variant = gear_nodes.get("helmet_aero_tail", null)
	if aero_tail != null and is_instance_valid(aero_tail) and aero_tail is Node3D:
		(aero_tail as Node3D).visible = (h_style == "aero")
	var trail_visor: Variant = gear_nodes.get("helmet_trail_visor", null)
	if trail_visor != null and is_instance_valid(trail_visor) and trail_visor is Node3D:
		(trail_visor as Node3D).visible = (h_style == "trail_visor")

	var w_style := str(payload.get("wheelStyle", "road_35"))
	for wn in gear_nodes.get("wheel_road", []):
		if wn != null and is_instance_valid(wn) and wn is Node3D:
			(wn as Node3D).visible = (w_style == "road_35")
	for wn in gear_nodes.get("wheel_aero", []):
		if wn != null and is_instance_valid(wn) and wn is Node3D:
			(wn as Node3D).visible = (w_style == "aero_carbon_60")
	for wn in gear_nodes.get("wheel_tanwall", []):
		if wn != null and is_instance_valid(wn) and wn is Node3D:
			(wn as Node3D).visible = (w_style == "gravel_tanwall")
	for wn in gear_nodes.get("wheel_knobby", []):
		if wn != null and is_instance_valid(wn) and wn is Node3D:
			(wn as Node3D).visible = (w_style == "trail_knobby")

	var acc_set: Dictionary = {}
	var acc_arr = payload.get("accessories", [])
	if typeof(acc_arr) == TYPE_ARRAY:
		for item in acc_arr:
			acc_set[str(item)] = true

	for key in ["frame_bag", "saddle_bag", "dual_bottles", "aero_bars", "radar_light", "mudguards"]:
		var n: Variant = gear_nodes.get(key, null)
		if n != null and is_instance_valid(n) and n is Node3D:
			(n as Node3D).visible = acc_set.has(key)
	gear_radar_active = acc_set.has("radar_light")

func _animate_actor(actor: Dictionary, delta: float, speed_mps: float, cadence_rpm: float) -> void:
	if not actor.get("is_glb", false):
		return
	var crank: float = fposmod(float(actor.get("crank", 0.0)) + (cadence_rpm / 60.0) * delta, 1.0)
	var wheel: float = fposmod(float(actor.get("wheel", 0.0)) + (speed_mps / 2.2) * delta, 1.0)
	actor["crank"] = crank
	actor["wheel"] = wheel

	var ap_raw: Variant = actor.get("anim", null)
	if ap_raw != null and is_instance_valid(ap_raw) and ap_raw is AnimationPlayer:
		var ap := ap_raw as AnimationPlayer
		if ap.has_animation("pedal"):
			if ap.current_animation != "pedal":
				ap.play("pedal")
				ap.pause()
			ap.seek(crank, true)

	var wf_raw: Variant = actor.get("wheel_f", null)
	if wf_raw != null and is_instance_valid(wf_raw) and wf_raw is Node3D:
		(wf_raw as Node3D).rotation.x = wheel * TAU
	var wr_raw: Variant = actor.get("wheel_r", null)
	if wr_raw != null and is_instance_valid(wr_raw) and wr_raw is Node3D:
		(wr_raw as Node3D).rotation.x = wheel * TAU

func _build_cockpit(parent: Node3D) -> void:
	cockpit_root = Node3D.new()
	cockpit_root.visible = false
	parent.add_child(cockpit_root)

	var mat_carbon := StandardMaterial3D.new()
	mat_carbon.albedo_color = Color(0.08, 0.09, 0.11)
	mat_carbon.metallic = 0.35
	mat_carbon.roughness = 0.32

	var mat_tape := StandardMaterial3D.new()
	mat_tape.albedo_color = Color(0.11, 0.11, 0.13)
	mat_tape.roughness = 0.88

	var mat_screen := StandardMaterial3D.new()
	mat_screen.albedo_color = Color(0.05, 0.08, 0.12)
	mat_screen.emission_enabled = true
	mat_screen.emission = Color(0.08, 0.18, 0.28)
	mat_screen.emission_energy_multiplier = 0.65

	# Stem
	var stem := MeshInstance3D.new()
	var sm := CylinderMesh.new()
	sm.top_radius = 0.015
	sm.bottom_radius = 0.017
	sm.height = 0.14
	stem.mesh = sm
	stem.material_override = mat_carbon
	stem.position = Vector3(0.0, 0.96, 0.44)
	stem.rotation_degrees = Vector3(84.0, 0.0, 0.0)
	cockpit_root.add_child(stem)

	# Aero handlebar top tube
	var bar := MeshInstance3D.new()
	var bm := CylinderMesh.new()
	bm.top_radius = 0.015
	bm.bottom_radius = 0.015
	bm.height = 0.44
	bar.mesh = bm
	bar.material_override = mat_tape
	bar.position = Vector3(0.0, 0.97, 0.50)
	bar.rotation_degrees = Vector3(0.0, 0.0, 90.0)
	cockpit_root.add_child(bar)

	# Left & Right sleek aero brake/shift hoods
	for side in [-1.0, 1.0]:
		var reach := MeshInstance3D.new()
		var rm := CylinderMesh.new()
		rm.top_radius = 0.014
		rm.bottom_radius = 0.014
		rm.height = 0.11
		reach.mesh = rm
		reach.material_override = mat_tape
		reach.position = Vector3(side * 0.215, 0.97, 0.55)
		reach.rotation_degrees = Vector3(90.0, 0.0, 0.0)
		cockpit_root.add_child(reach)

		var hood := MeshInstance3D.new()
		var hm := CapsuleMesh.new()
		hm.radius = 0.019
		hm.height = 0.095
		hood.mesh = hm
		hood.material_override = mat_carbon
		hood.position = Vector3(side * 0.215, 1.015, 0.60)
		hood.rotation_degrees = Vector3(-18.0, 0.0, 0.0)
		cockpit_root.add_child(hood)

	# Out-front GPS bike computer with bezel, zone LED bar & 3-line display
	var mat_bezel := StandardMaterial3D.new()
	mat_bezel.albedo_color = Color(0.04, 0.045, 0.055)
	mat_bezel.metallic = 0.28
	mat_bezel.roughness = 0.36

	cockpit_zone_mat = StandardMaterial3D.new()
	cockpit_zone_mat.albedo_color = Color(0.55, 0.58, 0.64)
	cockpit_zone_mat.emission_enabled = true
	cockpit_zone_mat.emission = Color(0.55, 0.58, 0.64)
	cockpit_zone_mat.emission_energy_multiplier = 2.2

	var comp_mount := Node3D.new()
	comp_mount.position = Vector3(0.0, 0.998, 0.59)
	comp_mount.rotation_degrees = Vector3(-24.0, 0.0, 0.0)
	cockpit_root.add_child(comp_mount)

	var bezel := MeshInstance3D.new()
	var bzm := BoxMesh.new()
	bzm.size = Vector3(0.107, 0.011, 0.139)
	bezel.mesh = bzm
	bezel.material_override = mat_bezel
	comp_mount.add_child(bezel)

	var comp := MeshInstance3D.new()
	var cm := BoxMesh.new()
	cm.size = Vector3(0.095, 0.004, 0.125)
	comp.mesh = cm
	comp.material_override = mat_screen
	comp.position = Vector3(0.0, 0.0045, 0.0)
	comp_mount.add_child(comp)

	var zone_bar := MeshInstance3D.new()
	var zbm := BoxMesh.new()
	zbm.size = Vector3(0.088, 0.003, 0.008)
	zone_bar.mesh = zbm
	zone_bar.material_override = cockpit_zone_mat
	zone_bar.position = Vector3(0.0, 0.0068, 0.0555)
	comp_mount.add_child(zone_bar)

	cockpit_label = Label3D.new()
	cockpit_label.text = "0 km/h\n0 rpm  +0.0%"
	cockpit_label.modulate = Color(0.88, 0.97, 1.0)
	cockpit_label.font_size = 40
	cockpit_label.outline_size = 6
	cockpit_label.pixel_size = 0.00019
	cockpit_label.position = Vector3(0.0, 0.009, -0.002)
	cockpit_label.rotation_degrees = Vector3(-90.0, 180.0, 0.0)
	comp_mount.add_child(cockpit_label)

	cockpit_line3_label = Label3D.new()
	cockpit_line3_label.text = ""
	cockpit_line3_label.visible = false
	cockpit_line3_label.modulate = Color(0.88, 0.97, 1.0)
	cockpit_line3_label.font_size = 40
	cockpit_line3_label.outline_size = 6
	cockpit_line3_label.pixel_size = 0.00019
	cockpit_line3_label.position = Vector3(0.0, 0.009, -0.015)
	cockpit_line3_label.rotation_degrees = Vector3(-90.0, 180.0, 0.0)
	comp_mount.add_child(cockpit_line3_label)

func _update_cockpit_display(s: Dictionary, grade_pct: float) -> void:
	var has_power: bool = s.has("powerW") and s["powerW"] != null
	var power_w: float = float(s.get("powerW", 0.0)) if has_power else 0.0
	var ftp_w: float = maxf(float(s.get("ftpW", 200.0)), 1.0)
	var hr_bpm: int = int(s.get("hrBpm", 0)) if (s.has("hrBpm") and s["hrBpm"] != null) else 0
	var workout_target_w: int = int(s.get("workoutTargetW", 0)) if (s.has("workoutTargetW") and s["workoutTargetW"] != null) else 0
	var workout_rem_sec: int = maxi(int(s.get("workoutRemainingSec", 0)) if (s.has("workoutRemainingSec") and s["workoutRemainingSec"] != null) else 0, 0)
	var ghost_active: bool = bool(s.get("ghostActive", false))
	# Sign convention: positive = rider ahead of ghost, negative = rider behind ghost
	var ghost_delta_sec: int = int(s.get("ghostDeltaSec", 0)) if (s.has("ghostDeltaSec") and s["ghostDeltaSec"] != null) else 0

	if cockpit_zone_mat != null and is_instance_valid(cockpit_zone_mat):
		var zcol := _workout_zone_color(power_w, workout_target_w, has_power) if workout_target_w > 0 else _coggan_zone_color(power_w, ftp_w, has_power)
		cockpit_zone_mat.albedo_color = zcol
		cockpit_zone_mat.emission = zcol

	if cockpit_label != null and is_instance_valid(cockpit_label):
		var speed_kmh: int = int(roundf(rider_speed * 3.6))
		var line1 := ("%d W  %d km/h" % [int(roundf(power_w)), speed_kmh]) if has_power else ("%d km/h" % speed_kmh)
		var line2 := "%d rpm  %+.1f%%" % [int(roundf(rider_cadence)), grade_pct]
		if hr_bpm > 0:
			line2 += "  ♥%d" % hr_bpm
		var line3 := ""
		var line3_color := Color(0.88, 0.97, 1.0)
		if workout_target_w > 0:
			var mm: int = int(float(workout_rem_sec) / 60.0)
			var ss: int = workout_rem_sec % 60
			line3 = "ERG %dW  %02d:%02d" % [workout_target_w, mm, ss]
		elif ghost_active:
			var abs_sec: int = absi(ghost_delta_sec)
			var gm: int = int(float(abs_sec) / 60.0)
			var gs: int = abs_sec % 60
			if ghost_delta_sec > 0:
				line3 = "GHOST -%d:%02d" % [gm, gs]
				line3_color = Color(0.24, 0.92, 0.48)
			elif ghost_delta_sec < 0:
				line3 = "GHOST +%d:%02d" % [gm, gs]
				line3_color = Color(1.0, 0.64, 0.18)
			else:
				line3 = "GHOST 0:00"
				line3_color = Color(0.55, 0.94, 1.0)
		else:
			line3 = _next_arch_text(rider_dist)
			if line3.is_empty():
				var draft_pct: int = int(s.get("draftSavingsPct", s.get("draftPct", 0)))
				if draft_pct >= 5:
					line3 = "%d%% DRAFT" % draft_pct
		cockpit_label.text = "%s\n%s" % [line1, line2]
		if cockpit_line3_label != null and is_instance_valid(cockpit_line3_label):
			if not line3.is_empty():
				cockpit_label.position.z = 0.011
				cockpit_line3_label.text = line3
				cockpit_line3_label.modulate = line3_color
				cockpit_line3_label.visible = true
			else:
				cockpit_label.position.z = -0.002
				cockpit_line3_label.visible = false
		elif not line3.is_empty():
			cockpit_label.text = "%s\n%s\n%s" % [line1, line2, line3]

func _workout_zone_color(power_w: float, target_w: int, has_power: bool) -> Color:
	if not has_power or target_w <= 0:
		return Color(0.55, 0.58, 0.64)
	var target_f := float(target_w)
	var tol := target_f * 0.05 + 0.001
	if power_w < target_f - tol:
		return Color(0.22, 0.56, 0.98)
	if power_w <= target_f + tol:
		return Color(0.18, 0.84, 0.44)
	if power_w <= target_f * 1.15:
		return Color(0.98, 0.46, 0.12)
	return Color(0.96, 0.18, 0.20)

func _coggan_zone_color(power_w: float, ftp_w: float, has_power: bool) -> Color:
	if not has_power:
		return Color(0.55, 0.58, 0.64)
	var pct := (power_w / maxf(ftp_w, 1.0)) * 100.0
	if pct < 55.0:
		return Color(0.55, 0.58, 0.64)
	if pct <= 75.0:
		return Color(0.22, 0.56, 0.98)
	if pct <= 90.0:
		return Color(0.18, 0.84, 0.44)
	if pct <= 105.0:
		return Color(0.98, 0.80, 0.16)
	if pct <= 120.0:
		return Color(0.98, 0.46, 0.12)
	return Color(0.96, 0.18, 0.20)

func _next_arch_text(dist_m: float) -> String:
	if route_arches.is_empty():
		return ""
	var local_d := fposmod(dist_m, track_length_m) if (track_loop and track_length_m > 0.0) else dist_m
	var best_diff := 3001.0
	var best_label := ""
	for item in route_arches:
		var arch_dict: Dictionary = item
		var arch_d: float = float(arch_dict.get("dist", 0.0))
		var diff: float = fposmod(arch_d - local_d, track_length_m) if (track_loop and track_length_m > 0.0) else (arch_d - local_d)
		if diff >= 0.0 and diff <= 3000.0 and diff < best_diff:
			best_diff = diff
			best_label = str(arch_dict.get("label", ""))
	if best_label.is_empty():
		return ""
	var tag := "SPRINT" if "SPRINT" in best_label else "KOM"
	if best_diff >= 995.0:
		return "%s %.1f km" % [tag, best_diff / 1000.0]
	return "%s %d m" % [tag, int(roundf(best_diff))]

func _find_animation_player(node: Node, depth: int = 0) -> AnimationPlayer:
	if node == null or not is_instance_valid(node) or depth > 24:
		return null
	if node is AnimationPlayer:
		return node as AnimationPlayer
	for c in node.get_children():
		var found := _find_animation_player(c, depth + 1)
		if found != null:
			return found
	return null

func _find_node_by_name(node: Node, target_name: String, depth: int = 0) -> Node3D:
	if node == null or not is_instance_valid(node) or depth > 24:
		return null
	if node is Node3D and node.name == target_name:
		return node as Node3D
	for c in node.get_children():
		var found := _find_node_by_name(c, target_name, depth + 1)
		if found != null:
			return found
	return null

func _apply_tron_visual(enabled: bool) -> void:
	var slots: Array = player_actor.get("surface_slots", [])
	var tron_zones := ["x_mat_frame", "x_mat_frame_accent", "x_mat_gear", "x_mat_bike"]
	var neon := Color(0.0, 0.94, 1.0)
	for item in slots:
		if typeof(item) != TYPE_DICTIONARY:
			continue
		var slot: Dictionary = item
		var zone: String = str(slot.get("zone", ""))
		if zone not in tron_zones:
			continue
		var sm_raw: Variant = slot.get("std", null)
		var sh_raw: Variant = slot.get("sh", null)
		if sm_raw != null and is_instance_valid(sm_raw) and sm_raw is StandardMaterial3D:
			var sm := sm_raw as StandardMaterial3D
			if enabled:
				sm.albedo_color = neon
				sm.emission_enabled = true
				sm.emission = neon
				sm.emission_energy_multiplier = 2.8
			else:
				sm.emission_enabled = false
				sm.emission_energy_multiplier = 0.0
		if sh_raw != null and is_instance_valid(sh_raw) and sh_raw is ShaderMaterial:
			(sh_raw as ShaderMaterial).set_shader_parameter("tron_glow", 1.0 if enabled else 0.0)
	if not enabled:
		if not pending_avatar_payload.is_empty():
			_apply_avatar_appearance(player_actor, pending_avatar_payload)
		elif not pending_avatar_colors.is_empty():
			_apply_avatar_colors(player_actor, pending_avatar_colors)

# ==============================================================================
# Living World: Circling Bird Flock
# ==============================================================================

func _setup_birds() -> void:
	bird_root = Node3D.new()
	bird_root.visible = graphics_particles_enabled
	add_child(bird_root)
	var mat := StandardMaterial3D.new()
	mat.albedo_color = Color(0.14, 0.15, 0.18)
	mat.roughness = 0.85

	var wing_mesh := BoxMesh.new()
	wing_mesh.size = Vector3(0.42, 0.025, 0.14)
	var body_mesh := BoxMesh.new()
	body_mesh.size = Vector3(0.10, 0.07, 0.34)

	for i in range(7):
		var b := Node3D.new()
		var body := MeshInstance3D.new()
		body.mesh = body_mesh
		body.material_override = mat
		b.add_child(body)

		var wl_pivot := Node3D.new()
		wl_pivot.position = Vector3(-0.04, 0.01, 0.0)
		var wl := MeshInstance3D.new()
		wl.mesh = wing_mesh
		wl.material_override = mat
		wl.position = Vector3(-0.21, 0.0, 0.0)
		wl_pivot.add_child(wl)
		b.add_child(wl_pivot)

		var wr_pivot := Node3D.new()
		wr_pivot.position = Vector3(0.04, 0.01, 0.0)
		var wr := MeshInstance3D.new()
		wr.mesh = wing_mesh
		wr.material_override = mat
		wr.position = Vector3(0.21, 0.0, 0.0)
		wr_pivot.add_child(wr)
		b.add_child(wr_pivot)

		bird_root.add_child(b)
		birds.append({
			"node": b,
			"wl": wl_pivot,
			"wr": wr_pivot,
			"radius": 24.0 + float(i) * 5.5,
			"alt": 20.0 + float(i % 4) * 4.5,
			"speed": 0.22 + float(i % 3) * 0.06,
			"phase": float(i) * 1.15,
		})

func _update_birds(_delta: float, anchor_pos: Vector3) -> void:
	if bird_root == null or not graphics_particles_enabled:
		return
	var center := anchor_pos + Vector3(0.0, 0.0, 0.0)
	for b in birds:
		var ang: float = anim_time * float(b["speed"]) + float(b["phase"])
		var rad: float = float(b["radius"])
		var alt: float = float(b["alt"]) + sin(ang * 2.0) * 1.6
		var pos := center + Vector3(cos(ang) * rad, alt, sin(ang) * rad)
		var bnode: Node3D = b["node"]
		bnode.position = pos
		bnode.rotation.y = -ang
		var flap := sin(anim_time * 5.8 + float(b["phase"]) * 3.0) * 0.42
		(b["wl"] as Node3D).rotation.z = flap
		(b["wr"] as Node3D).rotation.z = -flap

# ==============================================================================
# Track Kinematics, Slope-Aware Camera & Cloud Sky Atmosphere
# ==============================================================================

func _track_point_at(dist_m: float) -> Vector3:
	var n := track_e.size()
	if n < 2:
		return Vector3.ZERO
	var d := fposmod(dist_m, track_length_m) if (track_loop and track_length_m > 0.0) else clampf(dist_m, 0.0, track_length_m)
	var idx := clampi(int(d / track_step_m), 0, n - 2)
	var t := clampf((d - idx * track_step_m) / maxf(track_step_m, 0.01), 0.0, 1.0)
	var e := lerpf(track_e[idx], track_e[idx + 1], t)
	var nn := lerpf(track_n[idx], track_n[idx + 1], t)
	var u := lerpf(track_u[idx], track_u[idx + 1], t)
	return Vector3(e, u, -nn)

func _pose_at(dist_m: float) -> Dictionary:
	var n := track_e.size()
	if n < 2:
		return {"pos": Vector3.ZERO, "heading": 0.0, "grade": 0.0}
	var pos := _track_point_at(dist_m)
	var span := minf(3.5, maxf(track_step_m * 0.5, 0.5))
	var p_prev := _track_point_at(dist_m - span)
	var p_next := _track_point_at(dist_m + span)
	var de := p_next.x - p_prev.x
	var dn := -(p_next.z - p_prev.z)
	var du := p_next.y - p_prev.y
	var horiz := sqrt(de * de + dn * dn)
	if horiz < 0.01:
		var d := fposmod(dist_m, track_length_m) if (track_loop and track_length_m > 0.0) else clampf(dist_m, 0.0, track_length_m)
		var idx := clampi(int(d / track_step_m), 0, n - 2)
		de = track_e[idx + 1] - track_e[idx]
		dn = track_n[idx + 1] - track_n[idx]
		du = track_u[idx + 1] - track_u[idx]
		horiz = maxf(sqrt(de * de + dn * dn), 0.01)
	var heading := rad_to_deg(atan2(de, dn))
	var grade := clampf((du / horiz) * 100.0, -25.0, 25.0)
	return {"pos": pos, "heading": heading, "grade": grade}

func _rider_roll(dist_m: float, speed_mps: float, _grade_pct: float, cadence_rpm: float, crank: float) -> float:
	var p0 := _pose_at(dist_m - 12.0)
	var p1 := _pose_at(dist_m + 12.0)
	var dh := wrapf(float(p1["heading"]) - float(p0["heading"]), -180.0, 180.0)
	var kappa := deg_to_rad(dh) / 24.0
	var v := clampf(speed_mps, 0.0, 25.0)
	var corner_lean := clampf(-atan(v * v * kappa / 9.81) * 0.28, deg_to_rad(-5.5), deg_to_rad(5.5))
	var cad_w := 1.0 if (cadence_rpm >= 35.0 and cadence_rpm <= 82.0) else 0.35
	var rock := sin(crank * TAU) * deg_to_rad(1.5) * standing_blend * cad_w
	return clampf(corner_lean + rock, deg_to_rad(-6.5), deg_to_rad(6.5))

func _place_rig(rig: Node3D, pos: Vector3, heading_deg: float, grade_pct: float, roll_rad: float) -> void:
	rig.position = pos
	var yaw := deg_to_rad(180.0 - heading_deg)
	var pitch := -atan(clampf(grade_pct, -40.0, 40.0) / 100.0)
	rig.basis = Basis(Vector3.UP, yaw) * Basis(Vector3.RIGHT, pitch) * Basis(Vector3.BACK, roll_rad)

func _update_camera(delta: float, rider_pos: Vector3, heading_deg: float, grade_pct: float) -> void:
	var fwd := Vector3(sin(deg_to_rad(heading_deg)), 0.0, -cos(deg_to_rad(heading_deg)))
	var right := Vector3(cos(deg_to_rad(heading_deg)), 0.0, sin(deg_to_rad(heading_deg)))
	var desired_eye: Vector3
	var desired_target: Vector3
	match camera_mode:
		"HANDLEBAR":
			# Seated rider eye rigidly mounted right behind the 3D cockpit & bike computer
			var pitch_rad := atan(clampf(grade_pct, -25.0, 25.0) / 100.0)
			desired_eye = rider_pos + Vector3(0.0, 1.28, 0.0) + fwd * 0.22
			desired_target = rider_pos + Vector3(0.0, 1.08 + sin(pitch_rad) * 18.0, 0.0) + fwd * 18.0
		"DRONE":
			desired_eye = rider_pos - fwd * 14.0 + right * 15.0 + Vector3(0.0, 18.0, 0.0)
			desired_target = rider_pos + fwd * 6.0 + Vector3(0.0, 1.1, 0.0)
		_:
			# Slope-aware Zwift chase camera: follows road elevation behind & ahead of rider
			var back_pose := _pose_at(rider_dist - 4.15)
			var ahead_pose := _pose_at(rider_dist + 10.5)
			var back_y: float = (back_pose["pos"] as Vector3).y - floating_origin.y
			var ahead_y: float = (ahead_pose["pos"] as Vector3).y - floating_origin.y
			var eye_y := maxf(back_y + 1.98, rider_pos.y + 1.55)
			desired_eye = Vector3(rider_pos.x, eye_y, rider_pos.z) - fwd * 4.15 + right * 0.16
			desired_target = Vector3(rider_pos.x, lerpf(rider_pos.y, ahead_y, 0.65) + 1.18, rider_pos.z) + fwd * 10.5

	if cam_snapped or camera_mode == "HANDLEBAR":
		cam_eye = desired_eye
		if cam_snapped:
			cam_target = desired_target
			cam_snapped = false
		else:
			cam_target = cam_target.lerp(desired_target, 1.0 - exp(-delta / 0.06))
	else:
		var k := 1.0 - exp(-delta / 0.24)
		cam_eye = cam_eye.lerp(desired_eye, k)
		cam_target = cam_target.lerp(desired_target, k)

	camera.position = cam_eye
	camera.look_at(cam_target, Vector3.UP)
	var base_fov := 60.0 if camera_mode == "HANDLEBAR" else 55.0
	var speed_boost := clampf((rider_speed * 3.6 - 28.0) / 36.0, 0.0, 1.0) * 10.0
	var sprint_boost := 4.0 if (active_powerup_kind == "AERO" or float(latest_power_w) > latest_ftp_w * 1.35) else 0.0
	camera.fov = lerpf(camera.fov, base_fov + speed_boost + sprint_boost, clampf(delta * 4.0, 0.0, 1.0))

func _night_weight_for_hour(hour: float) -> float:
	var h := fposmod(hour, 24.0)
	if h >= 21.0 or h <= 5.2:
		return 1.0
	if h > 19.2 and h < 21.0:
		return smoothstep(19.2, 21.0, h)
	if h > 5.2 and h < 7.2:
		return 1.0 - smoothstep(5.2, 7.2, h)
	return 0.0

func _building_night_for_hour(hour: float) -> float:
	var h := fposmod(hour, 24.0)
	if h >= 20.2 or h <= 5.8:
		return 1.0
	if h > 18.45 and h < 20.2:
		return smoothstep(18.45, 20.2, h)
	if h > 5.8 and h < 7.6:
		return 1.0 - smoothstep(5.8, 7.6, h)
	return 0.0

func _bike_light_weight_for_hour(hour: float) -> float:
	var h := fposmod(hour, 24.0)
	if h >= 19.8 or h <= 6.0:
		return 1.0
	if h > 18.3 and h < 19.8:
		return smoothstep(18.3, 19.8, h)
	if h > 6.0 and h < 7.5:
		return 1.0 - smoothstep(6.0, 7.5, h)
	return 0.0

func _sync_dynamic_sky_params() -> void:
	current_hour = fposmod(14.4 + dynamic_sky_phase * 24.0, 24.0)
	var night_w := _night_weight_for_hour(current_hour)
	var sun_t := clampf((current_hour - 6.0) / 14.0, 0.0, 1.0)
	var warm_w := clampf(1.0 - sin(sun_t * PI) * 1.4, 0.0, 1.0) * (1.0 - night_w)
	current_haze = lerpf(0.22, 0.36, warm_w) * (1.0 - night_w * 0.35)

func _advance_dynamic_sky(delta: float) -> void:
	var dt := maxf(delta, 0.0)
	dynamic_sky_phase = fposmod(dynamic_sky_phase + dt / DYNAMIC_SKY_CYCLE_S, 1.0)
	dynamic_sky_accum += dt
	if dynamic_sky_accum >= DYNAMIC_SKY_UPDATE_INTERVAL_S:
		dynamic_sky_accum = fposmod(dynamic_sky_accum, DYNAMIC_SKY_UPDATE_INTERVAL_S)
		_sync_dynamic_sky_params()
		_apply_atmosphere()

func _sync_bike_lights(weight: float) -> void:
	var w := clampf(weight, 0.0, 1.0)
	var show := w > 0.01
	for ln in bike_light_nodes:
		if is_instance_valid(ln):
			(ln as Node3D).visible = show
	if headlight != null and is_instance_valid(headlight):
		headlight.light_energy = 13.0 * w
	if taillight != null and is_instance_valid(taillight):
		taillight.light_energy = 0.16 * w
	for entry_raw in bike_light_mats:
		var entry: Dictionary = entry_raw
		var mat := entry.get("mat", null) as StandardMaterial3D
		if mat != null and is_instance_valid(mat):
			mat.emission_energy_multiplier = float(entry.get("peak", 4.6)) * w

func _apply_sky(hour: float, haze: float) -> void:
	current_hour = hour
	current_haze = haze
	_apply_atmosphere()

func _is_winter_active() -> bool:
	return (sky_mode == "WINTER") or snow_enabled

func _sync_snow_particles() -> void:
	if snow_particles == null or not is_instance_valid(snow_particles):
		return
	var snow_active: bool = graphics_particles_enabled and _is_winter_active() and not garage_mode
	snow_particles.visible = snow_active
	snow_particles.emitting = snow_active

func _update_snow_particles(p_pos: Vector3) -> void:
	if snow_particles == null or not is_instance_valid(snow_particles):
		return
	var snow_active: bool = graphics_particles_enabled and _is_winter_active() and not garage_mode
	snow_particles.visible = snow_active
	snow_particles.emitting = snow_active
	if not snow_active:
		return
	if camera != null and is_instance_valid(camera) and camera_mode != "DRONE":
		var cam_fwd: Vector3 = -camera.global_transform.basis.z
		snow_particles.global_position = camera.global_position + cam_fwd * 5.5 + Vector3(0.0, 4.2, 0.0)
	else:
		snow_particles.global_position = p_pos + Vector3(0.0, 6.2, 0.0)

func _apply_atmosphere() -> void:
	var hour := fposmod(current_hour, 24.0)
	var haze := current_haze
	var night_f := _night_weight_for_hour(hour)
	current_night_factor = night_f
	var rain_f := 1.0 if rain_enabled else 0.0
	var is_winter: bool = _is_winter_active()
	var winter_f: float = 1.0 if is_winter else 0.0

	var t := clampf((hour - 6.0) / 14.0, 0.0, 1.0)
	var day_elev := sin(t * PI) * 52.0 + 12.0
	var day_azim := lerpf(-72.0, 72.0, t)
	var night_pos := ((hour - 20.0) / 10.0) if hour >= 20.0 else ((hour + 4.0) / 10.0)
	var moon_azim := lerpf(72.0, -72.0, smoothstep(0.12, 0.88, clampf(night_pos, 0.0, 1.0)))
	var sun_elev := lerpf(lerpf(day_elev, 24.0, night_f), 22.0, winter_f * 0.65)
	var sun_azim := lerpf(day_azim, moon_azim, night_f)
	var warm := clampf(1.0 - (day_elev - 12.0) / 28.0, 0.0, 1.0)
	if sun_light != null and is_instance_valid(sun_light):
		sun_light.rotation_degrees = Vector3(-sun_elev, sun_azim, 0.0)
		var clear_col := Color(1.0, lerpf(0.96, 0.78, warm), lerpf(0.90, 0.56, warm))
		var rain_col := Color(0.76, 0.82, 0.90)
		var day_light_col := clear_col.lerp(rain_col, rain_f * 0.78)
		var night_light_col := Color(0.32, 0.42, 0.68).lerp(Color(0.28, 0.34, 0.48), rain_f * 0.5)
		var winter_light_col: Color = Color(0.84, 0.90, 0.98)
		sun_light.light_color = day_light_col.lerp(night_light_col, night_f).lerp(winter_light_col, winter_f * 0.85)
		# Bedeckter Himmel wirft nur weiche, blasse Schatten
		var overcast := maxf(rain_f, winter_f)
		sun_light.shadow_opacity = lerpf(1.0, 0.40, overcast)
		sun_light.shadow_blur = lerpf(1.3, 3.0, overcast)
		var day_energy := lerpf(lerpf(1.80, 1.35, warm), 0.16, rain_f)
		sun_light.light_energy = lerpf(lerpf(day_energy, 0.60, night_f), 0.48, winter_f)

	var bike_light_w := maxf(_bike_light_weight_for_hour(hour), maxf(rain_f, winter_f * 0.65))
	_sync_bike_lights(bike_light_w)

	var dusk_w := _building_night_for_hour(hour)
	if rain_enabled:
		dusk_w = maxf(dusk_w, 0.30)
	if is_winter:
		dusk_w = maxf(dusk_w, 0.25)
	current_building_night = dusk_w
	_sync_building_night()
	_sync_streetlight_atmosphere()

	if world_env != null and is_instance_valid(world_env) and world_env.environment != null:
		var env := world_env.environment
		var base_fog := lerpf(0.00010, 0.00048, clampf(haze, 0.0, 1.0))
		var night_fog := lerpf(base_fog, maxf(base_fog, 0.00018), night_f)
		var weather_fog: float = lerpf(night_fog, 0.00145, rain_f)
		env.fog_density = lerpf(weather_fog, 0.00185, winter_f)
		env.fog_sun_scatter = lerpf(0.20, 0.10, winter_f)
		env.fog_sky_affect = lerpf(0.22, 0.42, winter_f)
		if not garage_mode:
			env.ambient_light_source = Environment.AMBIENT_SOURCE_SKY
			# Der Himmelswuerfel kommt in gl_compatibility viel zu dunkel an: Schatten unter Baeumen
			# waeren schwarz. Den Hauptteil traegt deshalb die Umgebungsfarbe.
			env.ambient_light_sky_contribution = 0.30
			var amb_day := Color(0.86, 0.89, 0.90).lerp(Color(0.58, 0.64, 0.72), rain_f)
			var amb_night := Color(0.18, 0.24, 0.40)
			var amb_winter: Color = Color(0.76, 0.83, 0.92)
			env.ambient_light_color = amb_day.lerp(amb_night, night_f).lerp(amb_winter, winter_f)
			env.ambient_light_energy = lerpf(lerpf(lerpf(1.70, 2.0, rain_f), 5.0, night_f), 1.55, winter_f)
		if env.sky != null and env.sky.sky_material is ShaderMaterial:
			var sm := env.sky.sky_material as ShaderMaterial
			var top_day := Color(lerpf(0.14, 0.22, warm), lerpf(0.40, 0.34, warm), lerpf(0.78, 0.58, warm)).lerp(Color(0.28, 0.33, 0.40), rain_f)
			var top_night := Color(0.03, 0.05, 0.14)
			var top_col := top_day.lerp(top_night, night_f).lerp(Color(0.45, 0.53, 0.63), winter_f)
			var hor_day := Color(lerpf(0.76, 0.96, warm), lerpf(0.85, 0.70, warm), lerpf(0.94, 0.52, warm)).lerp(Color(0.52, 0.57, 0.64), rain_f)
			var hor_night := Color(0.08, 0.12, 0.24)
			var hor_col := hor_day.lerp(hor_night, night_f).lerp(Color(0.77, 0.82, 0.88), winter_f)
			var cld_day := Color(1.0, lerpf(0.98, 0.84, warm), lerpf(0.99, 0.68, warm)).lerp(Color(0.58, 0.62, 0.68), rain_f)
			var cld_night := Color(0.28, 0.34, 0.48)
			var cld_col := cld_day.lerp(cld_night, night_f).lerp(Color(0.86, 0.90, 0.94), winter_f)
			var cld_shd_day := Color(lerpf(0.66, 0.76, warm), lerpf(0.75, 0.60, warm), lerpf(0.86, 0.60, warm)).lerp(Color(0.34, 0.38, 0.45), rain_f)
			var cld_shd_night := Color(0.12, 0.16, 0.26)
			var cld_shd := cld_shd_day.lerp(cld_shd_night, night_f).lerp(Color(0.56, 0.62, 0.70), winter_f)
			var ground_col: Color = Color(0.22, 0.27, 0.20).lerp(Color(0.06, 0.08, 0.14), night_f).lerp(Color(0.64, 0.68, 0.74), winter_f)
			sm.set_shader_parameter("sky_top_color", top_col)
			sm.set_shader_parameter("sky_horizon_color", hor_col)
			sm.set_shader_parameter("ground_color", ground_col)
			sm.set_shader_parameter("cloud_color", cld_col)
			sm.set_shader_parameter("cloud_shadow_color", cld_shd)
			sm.set_shader_parameter("cloud_coverage", lerpf(lerpf(0.36, 0.86, rain_f), 0.84, winter_f))
			sm.set_shader_parameter("night_factor", night_f)
			sm.set_shader_parameter("winter_factor", winter_f)
			env.fog_light_color = hor_col
			current_sky_top = top_col
			current_sky_horizon = hor_col

	if not has_prev_rider_dist and absf(current_snow_amount - winter_f) > 0.005:
		current_snow_amount = winter_f
		_sync_shader_snow_amount()
	_sync_snow_particles()
	if has_rider_scene_pos:
		_update_snow_particles(last_rider_scene_pos)
	_sync_water_atmosphere()

# ==============================================================================
# Segment Start/Finish Arch Gates, KM Markers, Lights, Holo-Beacon & Particles
# ==============================================================================

func _loop_signed_dist(target_d: float, ref_d: float) -> float:
	if not track_loop or track_length_m <= 0.0:
		return target_d - ref_d
	var diff: float = fposmod(target_d - ref_d, track_length_m)
	if diff > track_length_m * 0.5:
		diff -= track_length_m
	return diff

func _apply_segments_command(parsed: Dictionary) -> void:
	segments_received = true
	route_segments.clear()
	var raw_arr: Variant = parsed.get("segments", [])
	if typeof(raw_arr) == TYPE_ARRAY:
		var arr: Array = raw_arr as Array
		for item in arr:
			if typeof(item) != TYPE_DICTIONARY:
				continue
			var d: Dictionary = item as Dictionary
			var seg_id: String = str(d.get("id", ""))
			var kind: String = str(d.get("kind", "CLIMB")).to_upper()
			var start_d: float = float(d.get("startDistM", 0.0))
			var end_d: float = float(d.get("endDistM", 0.0))
			var lbl: String = str(d.get("label", ""))
			if is_nan(start_d) or is_inf(start_d) or is_nan(end_d) or is_inf(end_d) or end_d <= start_d:
				continue
			route_segments.append({
				"id": seg_id,
				"kind": kind,
				"startDistM": start_d,
				"endDistM": end_d,
				"label": lbl,
			})
	_rebuild_gate_specs_from_segments()
	_clear_segment_gates()
	if track_e.size() >= 2:
		_update_segment_gates_window(rider_dist)

func _rebuild_gate_specs_from_segments() -> void:
	gate_specs.clear()
	route_arches.clear()
	for seg_raw in route_segments:
		if typeof(seg_raw) != TYPE_DICTIONARY:
			continue
		var seg: Dictionary = seg_raw as Dictionary
		var seg_id: String = str(seg.get("id", ""))
		var kind: String = str(seg.get("kind", "CLIMB")).to_upper()
		var seg_lbl: String = str(seg.get("label", ""))
		var max_d: float = maxf(track_length_m, 0.0)
		var start_d: float = clampf(float(seg.get("startDistM", 0.0)), 0.0, max_d)
		var end_d: float = clampf(float(seg.get("endDistM", 0.0)), 0.0, max_d)
		if end_d <= start_d:
			continue
		gate_specs.append({
			"key": seg_id + "_start",
			"seg_id": seg_id,
			"kind": kind,
			"role": "START",
			"dist": start_d,
			"label": seg_lbl,
		})
		gate_specs.append({
			"key": seg_id + "_finish",
			"seg_id": seg_id,
			"kind": kind,
			"role": "FINISH",
			"dist": end_d,
			"label": seg_lbl,
		})
		var start_tag: String = "SPRINT START" if kind == "SPRINT" else "KOM START"
		var finish_tag: String = "SPRINT FINISH" if kind == "SPRINT" else "KOM FINISH"
		route_arches.append({ "dist": start_d, "label": start_tag })
		route_arches.append({ "dist": end_d, "label": finish_tag })

	if track_length_m >= 200.0:
		var near_start: bool = false
		for g_raw in gate_specs:
			var g: Dictionary = g_raw as Dictionary
			var gd: float = float(g.get("dist", -100.0))
			if absf(gd - 25.0) < 28.0:
				near_start = true
				break
		if not near_start:
			gate_specs.append({
				"key": "route_start",
				"seg_id": "",
				"kind": "ROUTE_START",
				"role": "ROUTE_START",
				"dist": 25.0,
				"label": "START",
			})
	gates_dirty = true

func _place_route_arches() -> void:
	if track_length_m < 200.0:
		_clear_segment_gates()
		return
	if segments_received:
		_rebuild_gate_specs_from_segments()
		_clear_segment_gates()
		_update_segment_gates_window(rider_dist)
		return

	# Fallback auto-detection when running standalone test scene before Kotlin sends SEGMENTS
	route_segments.clear()
	var kom_count: int = 0
	var i: int = 40 # start scanning after 200 m
	var n: int = track_u.size()
	var win: int = maxi(int(roundf(350.0 / maxf(track_step_m, 1.0))), 8)
	while i + win < n and kom_count < 4:
		var climb_m: float = track_u[i + win] - track_u[i]
		var avg_grade: float = (climb_m / (float(win) * track_step_m)) * 100.0
		if avg_grade >= 4.0:
			var start_d: float = float(i) * track_step_m
			var j: int = i + win
			while j + 6 < n and (track_u[j + 6] - track_u[j]) / (6.0 * track_step_m) * 100.0 >= 2.2:
				j += 6
			var end_d: float = float(j) * track_step_m
			kom_count += 1
			route_segments.append({
				"id": "fallback_climb_%d" % kom_count,
				"kind": "CLIMB",
				"startDistM": start_d,
				"endDistM": end_d,
				"label": "Climb %d" % kom_count,
			})
			i = j + int(roundf(600.0 / maxf(track_step_m, 1.0)))
		else:
			i += 10

	if track_length_m >= 1500.0:
		var sprint_end: float = track_length_m
		var sprint_start: float = maxf(0.0, sprint_end - 300.0)
		var overlaps: bool = false
		for seg_raw in route_segments:
			var seg: Dictionary = seg_raw as Dictionary
			if float(seg.get("startDistM", 0.0)) < sprint_end and float(seg.get("endDistM", 0.0)) > sprint_start:
				overlaps = true
				break
		if not overlaps:
			route_segments.append({
				"id": "fallback_sprint",
				"kind": "SPRINT",
				"startDistM": sprint_start,
				"endDistM": sprint_end,
				"label": "Sprint",
			})

	_rebuild_gate_specs_from_segments()
	_clear_segment_gates()
	_update_segment_gates_window(rider_dist)

func _clear_segment_gates() -> void:
	for gate_raw in active_segment_gates.values():
		if gate_raw != null and is_instance_valid(gate_raw) and gate_raw is Node:
			var gate_node: Node = gate_raw as Node
			if gate_node.get_parent() != null:
				gate_node.get_parent().remove_child(gate_node)
			gate_node.queue_free()
	active_segment_gates.clear()
	_prune_animated_flags()
	last_gate_update_dist = -1000000.0
	gates_dirty = true

func _update_segment_gates_window(dist_m: float) -> void:
	last_gate_update_dist = dist_m
	gates_dirty = false
	if arch_root == null or not is_instance_valid(arch_root) or track_e.size() < 2:
		return
	var local_d: float = fposmod(dist_m, track_length_m) if (track_loop and track_length_m > 0.0) else clampf(dist_m, 0.0, track_length_m)
	var wanted_specs: Dictionary = {}
	for spec_raw in gate_specs:
		if typeof(spec_raw) != TYPE_DICTIONARY:
			continue
		var spec: Dictionary = spec_raw as Dictionary
		var key: String = str(spec.get("key", ""))
		var gdist: float = float(spec.get("dist", 0.0))
		var signed_d: float = _loop_signed_dist(gdist, local_d)
		if signed_d >= -GATE_WINDOW_BEHIND_M and signed_d <= GATE_WINDOW_AHEAD_M:
			wanted_specs[key] = spec

	var removed_any: bool = false
	for existing_key in active_segment_gates.keys():
		if not wanted_specs.has(existing_key):
			var node_raw: Variant = active_segment_gates[existing_key]
			active_segment_gates.erase(existing_key)
			if node_raw != null and is_instance_valid(node_raw) and node_raw is Node:
				var node: Node = node_raw as Node
				if node.get_parent() != null:
					node.get_parent().remove_child(node)
				node.queue_free()
			removed_any = true
	if removed_any:
		_prune_animated_flags()

	for key in wanted_specs.keys():
		if not active_segment_gates.has(key):
			var spec: Dictionary = wanted_specs[key] as Dictionary
			var gate_node: Node3D = _create_segment_gate_node(spec)
			arch_root.add_child(gate_node)
			active_segment_gates[key] = gate_node

func _create_segment_gate_node(spec: Dictionary) -> Node3D:
	var dist_m: float = float(spec.get("dist", 0.0))
	var kind: String = str(spec.get("kind", "CLIMB"))
	var role: String = str(spec.get("role", "START"))
	var label_raw: String = str(spec.get("label", ""))
	var is_finish: bool = (role == "FINISH")
	var is_sprint: bool = (kind == "SPRINT")

	var accent: Color
	if kind == "ROUTE_START":
		accent = Color(0.98, 0.44, 0.08)
	elif is_sprint:
		accent = Color(1.0, 0.84, 0.16) if is_finish else Color(0.06, 0.86, 0.96)
	else:
		accent = Color(1.0, 0.72, 0.12) if is_finish else Color(0.98, 0.34, 0.10)

	var pose: Dictionary = _pose_at(dist_m)
	var surf: Dictionary = _surface_info_at(dist_m)
	var road_hw: float = float(surf.get("half_width", 2.5))
	var pillar_half_x: float = maxf(3.15, road_hw + 0.65)
	var span_w: float = pillar_half_x * 2.0 + 0.42

	var arch: Node3D = Node3D.new()

	var mat_carbon := StandardMaterial3D.new()
	mat_carbon.albedo_color = Color(0.11, 0.13, 0.17)
	mat_carbon.metallic = 0.48
	mat_carbon.roughness = 0.34

	var mat_glow := StandardMaterial3D.new()
	mat_glow.albedo_color = accent
	mat_glow.emission_enabled = true
	mat_glow.emission = accent
	mat_glow.emission_energy_multiplier = 2.6 if is_finish else 2.0

	var mat_beam_panel := StandardMaterial3D.new()
	if is_finish:
		mat_beam_panel.albedo_color = Color(0.18, 0.20, 0.26)
	elif is_sprint:
		mat_beam_panel.albedo_color = Color(0.06, 0.18, 0.24)
	else:
		mat_beam_panel.albedo_color = Color(0.22, 0.12, 0.08)
	mat_beam_panel.metallic = 0.22
	mat_beam_panel.roughness = 0.42

	for side in [-1.0, 1.0]:
		var sx: float = float(side) * pillar_half_x
		var pillar := MeshInstance3D.new()
		var cm := CylinderMesh.new()
		cm.top_radius = 0.12
		cm.bottom_radius = 0.18
		cm.height = 5.05
		pillar.mesh = cm
		pillar.material_override = mat_carbon
		pillar.position = Vector3(sx, 2.15, 0.0)
		pillar.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_ON
		arch.add_child(pillar)

		var plinth := MeshInstance3D.new()
		var plm := BoxMesh.new()
		plm.size = Vector3(0.46, 0.38, 0.46)
		plinth.mesh = plm
		plinth.material_override = mat_carbon
		plinth.position = Vector3(sx, 0.08, 0.0)
		arch.add_child(plinth)

		var strip := MeshInstance3D.new()
		var sm := BoxMesh.new()
		sm.size = Vector3(0.07, 3.85, 0.28)
		strip.mesh = sm
		strip.material_override = mat_glow
		strip.position = Vector3(float(side) * (pillar_half_x - 0.16), 2.25, 0.0)
		arch.add_child(strip)

	var truss := MeshInstance3D.new()
	var tm := BoxMesh.new()
	tm.size = Vector3(span_w, 0.80, 0.28)
	truss.mesh = tm
	truss.material_override = mat_beam_panel
	truss.position = Vector3(0.0, 4.38, 0.0)
	truss.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_ON
	arch.add_child(truss)

	var led_bar := MeshInstance3D.new()
	var lm := BoxMesh.new()
	lm.size = Vector3(span_w - 0.24, 0.11, 0.32)
	led_bar.mesh = lm
	led_bar.material_override = mat_glow
	led_bar.position = Vector3(0.0, 3.94, 0.0)
	arch.add_child(led_bar)

	if is_finish:
		var crown_bar := MeshInstance3D.new()
		var cbm := BoxMesh.new()
		cbm.size = Vector3(span_w - 0.24, 0.09, 0.32)
		crown_bar.mesh = cbm
		crown_bar.material_override = mat_glow
		crown_bar.position = Vector3(0.0, 4.80, 0.0)
		arch.add_child(crown_bar)
		_add_checkered_finish_strip(arch, span_w)

	var banner_text: String = _format_gate_banner_text(kind, role, label_raw)
	var text_y: float = 4.44 if is_finish else 4.38
	var f_size: int = 58 if "\n" in banner_text else 72
	for face_idx in range(2):
		var lbl := Label3D.new()
		lbl.text = banner_text
		lbl.modulate = Color(1.0, 1.0, 1.0)
		lbl.font_size = f_size
		lbl.outline_size = 10
		lbl.pixel_size = 0.0058
		lbl.position = Vector3(0.0, text_y, -0.175 if face_idx == 0 else 0.175)
		lbl.rotation_degrees = Vector3(0.0, 180.0 if face_idx == 0 else 0.0, 0.0)
		arch.add_child(lbl)

	if is_finish:
		_add_arch_crowd_and_flags(arch, dist_m, accent, mat_carbon, pillar_half_x)

	arch.position = pose["pos"] as Vector3
	arch.rotation.y = deg_to_rad(180.0 - float(pose["heading"]))
	return arch

func _format_gate_banner_text(kind: String, role: String, label_raw: String) -> String:
	if kind == "ROUTE_START":
		return "START"
	var clean_lbl: String = label_raw.strip_edges().to_upper()
	if kind == "SPRINT":
		var base: String = "SPRINT FINISH" if role == "FINISH" else "SPRINT START"
		if clean_lbl.is_empty() or clean_lbl == "SPRINT":
			return base
		return "%s\n%s" % [base, clean_lbl]
	var climb_base: String = "KOM FINISH" if role == "FINISH" else "KOM START"
	if clean_lbl.is_empty():
		return climb_base
	return "%s\n%s" % [climb_base, clean_lbl]

func _add_checkered_finish_strip(arch: Node3D, span_w: float) -> void:
	var cols: int = 12
	var rows: int = 2
	var usable_w: float = maxf(span_w - 0.56, 4.0)
	var cw: float = usable_w / float(cols)
	var ch: float = 0.092

	var white_xforms: Array[Transform3D] = []
	var black_xforms: Array[Transform3D] = []
	for r in range(rows):
		var y: float = 4.04 + (float(r) - 0.5) * ch
		for c in range(cols):
			var x: float = -usable_w * 0.5 + (float(c) + 0.5) * cw
			var xf: Transform3D = Transform3D(Basis.IDENTITY, Vector3(x, y, 0.0))
			if (r + c) % 2 == 0:
				white_xforms.append(xf)
			else:
				black_xforms.append(xf)

	var mat_white := StandardMaterial3D.new()
	mat_white.albedo_color = Color(0.96, 0.97, 0.99)
	mat_white.emission_enabled = true
	mat_white.emission = Color(0.92, 0.96, 1.0)
	mat_white.emission_energy_multiplier = 0.65

	var mat_black := StandardMaterial3D.new()
	mat_black.albedo_color = Color(0.05, 0.06, 0.08)
	mat_black.roughness = 0.45

	var mesh_w := BoxMesh.new()
	mesh_w.size = Vector3(cw * 0.98, ch * 0.96, 0.305)
	mesh_w.material = mat_white

	var mesh_b := BoxMesh.new()
	mesh_b.size = Vector3(cw * 0.98, ch * 0.96, 0.305)
	mesh_b.material = mat_black

	_spawn_tile_multimesh(arch, "finish_check_white", mesh_w, white_xforms)
	_spawn_tile_multimesh(arch, "finish_check_black", mesh_b, black_xforms)

func _check_segment_finish_crossing(prev_dist_m: float, cur_dist_m: float) -> void:
	if route_segments.is_empty() or track_length_m <= 0.0:
		return
	if absf(cur_dist_m - prev_dist_m) > 60.0:
		return
	var prev_local: float = fposmod(prev_dist_m, track_length_m) if track_loop else clampf(prev_dist_m, 0.0, track_length_m)
	var cur_local: float = fposmod(cur_dist_m, track_length_m) if track_loop else clampf(cur_dist_m, 0.0, track_length_m)
	var wrapped: bool = track_loop and prev_local > track_length_m * 0.8 and cur_local < track_length_m * 0.2

	for seg_raw in route_segments:
		if typeof(seg_raw) != TYPE_DICTIONARY:
			continue
		var seg: Dictionary = seg_raw as Dictionary
		var seg_id: String = str(seg.get("id", ""))
		var end_d: float = float(seg.get("endDistM", -1.0))
		if end_d <= 0.0:
			continue
		var crossed: bool = false
		if not track_loop and end_d >= track_length_m - 2.0:
			var trigger_d: float = end_d - 0.5
			crossed = (prev_local < trigger_d and cur_local >= trigger_d)
		elif wrapped:
			crossed = (prev_local < end_d and end_d >= track_length_m * 0.8) or (end_d <= cur_local)
		else:
			crossed = (prev_local < end_d and cur_local >= end_d)
		if crossed:
			_trigger_segment_finish_confetti(seg_id, end_d)

func _trigger_segment_finish_confetti(seg_id: String, finish_d: float) -> void:
	if garage_mode or not graphics_particles_enabled:
		return
	if segment_confetti_particles == null or not is_instance_valid(segment_confetti_particles):
		return
	var key: String = seg_id if not seg_id.is_empty() else ("dist_%d" % int(roundf(finish_d)))
	var last_t: float = float(segment_confetti_times.get(key, -999.0))
	if anim_time - last_t < 4.0:
		return
	segment_confetti_times[key] = anim_time

	if track_e.size() >= 2:
		var pose: Dictionary = _pose_at(finish_d)
		var world_pos: Vector3 = pose["pos"] as Vector3
		segment_confetti_particles.global_position = (world_pos - floating_origin) + Vector3(0.0, 3.85, 0.0)
		segment_confetti_particles.rotation.y = deg_to_rad(180.0 - float(pose["heading"]))
	else:
		segment_confetti_particles.global_position = player_rig.global_position + Vector3(0.0, 3.5, 0.0)
	segment_confetti_particles.visible = true
	segment_confetti_particles.restart()
	segment_confetti_particles.emitting = true

func _setup_km_markers() -> void:
	if km_marker_root != null and is_instance_valid(km_marker_root):
		return
	km_marker_root = Node3D.new()
	km_marker_root.name = "KmMarkersRoot"
	add_child(km_marker_root)

	var mat_post := StandardMaterial3D.new()
	mat_post.albedo_color = Color(0.15, 0.17, 0.21)
	mat_post.metallic = 0.35
	mat_post.roughness = 0.55

	var mat_plate := StandardMaterial3D.new()
	mat_plate.albedo_color = Color(0.08, 0.11, 0.16)
	mat_plate.roughness = 0.42

	var mat_accent := StandardMaterial3D.new()
	mat_accent.albedo_color = Color(0.18, 0.72, 0.98)
	mat_accent.emission_enabled = true
	mat_accent.emission = Color(0.18, 0.72, 0.98)
	mat_accent.emission_energy_multiplier = 1.15

	var post_mesh := BoxMesh.new()
	post_mesh.size = Vector3(0.075, 1.56, 0.065)
	post_mesh.material = mat_post

	var plate_mesh := BoxMesh.new()
	plate_mesh.size = Vector3(0.74, 0.34, 0.045)
	plate_mesh.material = mat_plate

	var bar_mesh := BoxMesh.new()
	bar_mesh.size = Vector3(0.74, 0.045, 0.052)
	bar_mesh.material = mat_accent

	km_marker_pool.clear()
	for i in range(KM_POOL_SIZE):
		var marker := Node3D.new()
		marker.name = "KmMarker_%d" % i
		marker.visible = false

		var post := MeshInstance3D.new()
		post.mesh = post_mesh
		post.position = Vector3(0.0, 0.40, 0.012)
		post.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
		marker.add_child(post)

		var plate := MeshInstance3D.new()
		plate.mesh = plate_mesh
		plate.position = Vector3(0.0, 1.32, 0.0)
		plate.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
		marker.add_child(plate)

		var bar := MeshInstance3D.new()
		bar.mesh = bar_mesh
		bar.position = Vector3(0.0, 1.49, 0.0)
		bar.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
		marker.add_child(bar)

		var lbl := Label3D.new()
		lbl.text = "%d km" % (i + 1)
		lbl.modulate = Color(1.0, 1.0, 1.0)
		lbl.font_size = 56
		lbl.outline_size = 8
		lbl.pixel_size = 0.0042
		lbl.position = Vector3(0.0, 1.31, -0.034)
		lbl.rotation_degrees = Vector3(0.0, 180.0, 0.0)
		marker.add_child(lbl)

		km_marker_root.add_child(marker)
		km_marker_pool.append({ "node": marker, "label": lbl })

func _hide_km_marker_pool() -> void:
	for entry_raw in km_marker_pool:
		var entry: Dictionary = entry_raw as Dictionary
		var node_raw: Variant = entry.get("node", null)
		if node_raw != null and is_instance_valid(node_raw) and node_raw is Node3D:
			(node_raw as Node3D).visible = false
	last_km_update_dist = -1000000.0
	km_markers_dirty = true

func _update_km_markers(dist_m: float) -> void:
	last_km_update_dist = dist_m
	km_markers_dirty = false
	if garage_mode or track_e.size() < 2 or track_length_m < 1000.0 or km_marker_pool.is_empty():
		_hide_km_marker_pool()
		return
	var local_d: float = fposmod(dist_m, track_length_m) if (track_loop and track_length_m > 0.0) else clampf(dist_m, 0.0, track_length_m)
	var max_km: int = int(floorf((track_length_m - 15.0) / 1000.0))
	if max_km < 1:
		_hide_km_marker_pool()
		return

	var visible_kms: Array = []
	for km_idx in range(1, max_km + 1):
		var km_dist: float = float(km_idx) * 1000.0
		var signed_d: float = _loop_signed_dist(km_dist, local_d)
		if signed_d >= -KM_WINDOW_BEHIND_M and signed_d <= KM_WINDOW_AHEAD_M:
			visible_kms.append({ "km": km_idx, "dist": km_dist, "signed": signed_d })

	visible_kms.sort_custom(func(a, b):
		var da: Dictionary = a as Dictionary
		var db: Dictionary = b as Dictionary
		return float(da.get("signed", 0.0)) < float(db.get("signed", 0.0))
	)

	var show_count: int = mini(visible_kms.size(), km_marker_pool.size())
	for i in range(km_marker_pool.size()):
		var pool_entry: Dictionary = km_marker_pool[i] as Dictionary
		var m_node_raw: Variant = pool_entry.get("node", null)
		var m_lbl_raw: Variant = pool_entry.get("label", null)
		if m_node_raw == null or not is_instance_valid(m_node_raw) or not (m_node_raw is Node3D):
			continue
		var m_node: Node3D = m_node_raw as Node3D
		if i < show_count:
			var km_item: Dictionary = visible_kms[i] as Dictionary
			var km_idx: int = int(km_item.get("km", 1))
			var km_dist: float = float(km_item.get("dist", 1000.0))
			var pose: Dictionary = _pose_at(km_dist)
			var pos: Vector3 = pose["pos"] as Vector3
			var heading_deg: float = float(pose["heading"])
			var right_vec: Vector3 = Vector3(cos(deg_to_rad(heading_deg)), 0.0, sin(deg_to_rad(heading_deg)))
			var surf: Dictionary = _surface_info_at(km_dist)
			var hw: float = float(surf.get("half_width", 2.5))
			var lat_off: float = maxf(hw + 0.95, 3.35)
			if _is_near_arch(km_dist):
				lat_off += 0.85
			m_node.position = pos + right_vec * lat_off
			m_node.rotation.y = deg_to_rad(180.0 - heading_deg)
			if m_lbl_raw != null and is_instance_valid(m_lbl_raw) and m_lbl_raw is Label3D:
				(m_lbl_raw as Label3D).text = "%d km" % km_idx
			m_node.visible = true
		else:
			m_node.visible = false

func _place_roadside_posts() -> void:
	if track_e.size() < 2 or track_length_m < 48.0:
		return
	var max_pairs := 130 # capped at max 260 posts total (left + right)
	var step_m := maxf(48.0, track_length_m / float(max_pairs))
	var body_xforms: Array[Transform3D] = []
	var strip_xforms: Array[Transform3D] = []
	var d := 48.0
	while d < track_length_m - 12.0 and body_xforms.size() + 2 <= 260:
		var pose := _pose_at(d)
		var pos: Vector3 = pose["pos"]
		var heading_deg: float = float(pose["heading"])
		var right_vec := Vector3(cos(deg_to_rad(heading_deg)), 0.0, sin(deg_to_rad(heading_deg)))
		var rot_basis := Basis(Vector3.UP, deg_to_rad(180.0 - heading_deg))
		for side in [-1.0, 1.0]:
			var edge_pos := pos + right_vec * (float(side) * 3.15)
			body_xforms.append(Transform3D(rot_basis, edge_pos + Vector3(0.0, 0.44, 0.0)))
			strip_xforms.append(Transform3D(rot_basis, edge_pos + Vector3(0.0, 0.74, 0.0)))
		d += step_m

	if body_xforms.is_empty():
		return

	var body_mat := StandardMaterial3D.new()
	body_mat.albedo_color = Color(0.86, 0.88, 0.90)
	body_mat.roughness = 0.62

	var body_mesh := BoxMesh.new()
	body_mesh.size = Vector3(0.11, 0.95, 0.06)
	body_mesh.material = body_mat

	var body_mm := MultiMesh.new()
	body_mm.transform_format = MultiMesh.TRANSFORM_3D
	body_mm.mesh = body_mesh
	body_mm.instance_count = body_xforms.size()
	for i in range(body_xforms.size()):
		body_mm.set_instance_transform(i, body_xforms[i])

	var body_mmi := MultiMeshInstance3D.new()
	body_mmi.multimesh = body_mm
	body_mmi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	arch_root.add_child(body_mmi)

	var strip_mat := StandardMaterial3D.new()
	strip_mat.albedo_color = Color(1.0, 0.90, 0.68)
	strip_mat.roughness = 0.25
	strip_mat.emission_enabled = true
	strip_mat.emission = Color(1.0, 0.84, 0.52)
	strip_mat.emission_energy_multiplier = 1.65

	var strip_mesh := BoxMesh.new()
	strip_mesh.size = Vector3(0.12, 0.14, 0.07)
	strip_mesh.material = strip_mat

	var strip_mm := MultiMesh.new()
	strip_mm.transform_format = MultiMesh.TRANSFORM_3D
	strip_mm.mesh = strip_mesh
	strip_mm.instance_count = strip_xforms.size()
	for i in range(strip_xforms.size()):
		strip_mm.set_instance_transform(i, strip_xforms[i])

	var strip_mmi := MultiMeshInstance3D.new()
	strip_mmi.multimesh = strip_mm
	strip_mmi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	arch_root.add_child(strip_mmi)

# ==============================================================================
# 3D Roadside Vegetation (MultiMeshInstance3D + GLES3 Wind Grass Shader)
# ==============================================================================

const VEG_STATION_STEP_M: float = 0.90
const VEG_TEST_STEP_M: float = 1.50
const VEG_MAX_TUFTS_PER_TILE: int = 3000
const VEG_MAX_TEST_TUFTS: int = 6000
const VEG_TILE_HALF_M: float = 128.0
const VEG_GRID_CELLS: int = 32
const VEG_CELL_SIZE_M: float = 8.0

func _veg_hash01(a: int, b: int, c: int) -> float:
	var h: int = (a * 374761393 + b * 668265263 + c * 2147483647) & 0x7fffffff
	h = ((h ^ (h >> 13)) * 1274126177) & 0x7fffffff
	h = (h ^ (h >> 16)) & 0x7fffffff
	return float(h & 0xffff) / 65535.0

func _parse_vegetation_quality(parsed: Dictionary) -> int:
	var explicit_q: String = str(parsed.get("quality", "")).to_upper()
	if explicit_q == "ULTRA":
		return 2
	if explicit_q == "HIGH":
		return 1
	if explicit_q == "STANDARD":
		return 0
	var shadows_on := bool(parsed.get("shadows", true))
	var draw_d := float(parsed.get("drawDist", 1800.0))
	var shadow_d := float(parsed.get("shadowDist", 140.0))
	if not shadows_on and draw_d < 1500.0:
		return 0
	if draw_d >= 2600.0 or shadow_d >= 200.0:
		return 2
	if draw_d >= 2000.0 or shadow_d >= 140.0:
		return 1
	return 0

func _update_vegetation_quality() -> void:
	if vegetation_quality > 0:
		if tiles_meta.is_empty() and vegetation_nodes.is_empty() and track_e.size() >= 2:
			_spawn_roadside_vegetation()
		else:
			for tid in loaded_tiles.keys():
				if not str(tid).begins_with("L0_"):
					continue
				var tile_raw: Variant = loaded_tiles[tid]
				if tile_raw == null or not is_instance_valid(tile_raw) or not (tile_raw is Node3D):
					continue
				var tile_node: Node3D = tile_raw as Node3D
				if not tile_node.is_queued_for_deletion() and not tile_node.has_meta("veg_spawned"):
					var t_meta_raw: Variant = tile_node.get_meta("tile_meta", {})
					if typeof(t_meta_raw) == TYPE_DICTIONARY:
						_spawn_roadside_vegetation(tile_node, t_meta_raw as Dictionary)
	_prune_vegetation_nodes()
	for item in vegetation_nodes:
		var entry: Dictionary = item
		var mmi_raw: Variant = entry.get("mmi", null)
		if mmi_raw == null or not is_instance_valid(mmi_raw) or not (mmi_raw is MultiMeshInstance3D):
			continue
		var mmi := mmi_raw as MultiMeshInstance3D
		if mmi.is_queued_for_deletion() or mmi.multimesh == null:
			continue
		var mm := mmi.multimesh
		if vegetation_quality == 0:
			mmi.visible = false
			mm.visible_instance_count = 0
		elif vegetation_quality == 1:
			mmi.visible = true
			mm.visible_instance_count = int(entry.get("high_count", mm.instance_count))
		else:
			mmi.visible = true
			mm.visible_instance_count = -1

func _is_veg_entry_alive(entry: Dictionary) -> bool:
	var owner_raw: Variant = entry.get("owner", null)
	if owner_raw != null:
		if not is_instance_valid(owner_raw) or (owner_raw is Node and (owner_raw as Node).is_queued_for_deletion()):
			return false
	var mmi_raw: Variant = entry.get("mmi", null)
	if mmi_raw == null or not is_instance_valid(mmi_raw) or not (mmi_raw is MultiMeshInstance3D):
		return false
	var mmi := mmi_raw as MultiMeshInstance3D
	if mmi.is_queued_for_deletion():
		return false
	var p := mmi.get_parent()
	if p != null and (not is_instance_valid(p) or p.is_queued_for_deletion()):
		return false
	return true

func _drop_vegetation_for_owner(owner_node: Node) -> void:
	if owner_node == null or vegetation_nodes.is_empty():
		return
	var alive: Array = []
	for item in vegetation_nodes:
		var entry: Dictionary = item
		var entry_owner: Variant = entry.get("owner", null)
		var mmi_raw: Variant = entry.get("mmi", null)
		var belongs: bool = (entry_owner != null and is_instance_valid(entry_owner) and entry_owner == owner_node)
		if not belongs and mmi_raw != null and is_instance_valid(mmi_raw) and mmi_raw is Node:
			belongs = ((mmi_raw as Node).get_parent() == owner_node)
		if belongs:
			if mmi_raw != null and is_instance_valid(mmi_raw) and mmi_raw is Node:
				var mnode := mmi_raw as Node
				if not mnode.is_queued_for_deletion():
					mnode.queue_free()
			continue
		if _is_veg_entry_alive(entry):
			alive.append(entry)
	vegetation_nodes = alive

func _prune_vegetation_nodes() -> void:
	var alive: Array = []
	for item in vegetation_nodes:
		var entry: Dictionary = item
		if _is_veg_entry_alive(entry):
			alive.append(entry)
	vegetation_nodes = alive

func _clear_roadside_vegetation() -> void:
	for item in vegetation_nodes:
		var entry: Dictionary = item
		var mmi_raw: Variant = entry.get("mmi", null)
		if mmi_raw != null and is_instance_valid(mmi_raw) and mmi_raw is MultiMeshInstance3D:
			var mmi := mmi_raw as MultiMeshInstance3D
			if not mmi.is_queued_for_deletion():
				mmi.queue_free()
	vegetation_nodes.clear()

func _build_grass_tuft_mesh() -> ArrayMesh:
	if grass_shader != null:
		var sh := ShaderMaterial.new()
		sh.shader = grass_shader
		sh.set_shader_parameter("blades_tex", _load_image_texture_res("res://textures/foliage/gras.png", false))
		sh.set_shader_parameter("wind_strength", 0.06)
		sh.set_shader_parameter("wind_speed", 1.85)
		sh.set_shader_parameter("wetness", current_wetness)
		sh.set_shader_parameter("snow_amount", current_snow_amount)
		sh.set_shader_parameter("fade_start", 45.0)
		sh.set_shader_parameter("fade_end", 85.0)
		grass_material = sh
	else:
		grass_material = null

	var verts := PackedVector3Array()
	var widths := PackedVector3Array()
	var uvs := PackedVector2Array()
	var colors := PackedColorArray()
	var indices := PackedInt32Array()

	# Ein Rasenfleck von rund 2 m: 46 Horste, jeder eine Karte mit einem der vier
	# gezeichneten Motive, dazu drei Bluetenstiele.
	for c in range(46):
		var spread := 0.98 * sqrt((float(c) + 0.4) / 46.0)
		var at := Vector3(cos(float(c) * 2.399963), 0.0, sin(float(c) * 2.399963)) * spread
		at += Vector3(_veg_hash01(c, 13, 3) - 0.5, 0.0, _veg_hash01(c, 17, 3) - 0.5) * 0.16
		var ang := _veg_hash01(c, 1, 5) * TAU
		var size := lerpf(0.17, 0.36, pow(_veg_hash01(c, 7, 13), 1.6)) * lerpf(1.0, 0.75, spread)
		var side := Vector3(cos(ang), 0.0, sin(ang)) * size * 0.62
		var out_dir := Vector3(-sin(ang), 0.0, cos(ang)) * lerpf(-0.35, 0.35, _veg_hash01(c, 5, 11)) * size
		var height := size
		var tone := lerpf(0.88, 1.12, _veg_hash01(c, 11, 19))
		var u0 := 0.25 * floorf(4.0 * _veg_hash01(c, 9, 17))
		var base := verts.size()
		for row in range(2):
			for sgn in [0.0, 1.0]:
				verts.append(at + side * (float(sgn) * 2.0 - 1.0) + out_dir * float(row) + Vector3(0.0, height * float(row), 0.0))
				uvs.append(Vector2(u0 + 0.004 + 0.242 * float(sgn), float(row)))
				colors.append(Color(tone, tone, tone))
		for idx in [0, 1, 2, 1, 3, 2]:
			indices.append(base + int(idx))

	for f in range(3):
		var root := Vector3(cos(float(f) * 2.3) * 0.55, 0.0, sin(float(f) * 2.3) * 0.55)
		var top := root + Vector3(0.03, 0.27 + 0.05 * float(f), 0.02)
		var stem := verts.size()
		for v in [root - Vector3(0.004, 0.0, 0.0), root + Vector3(0.004, 0.0, 0.0), top]:
			verts.append(v)
			colors.append(Color(0.12, 0.20, 0.08))
		uvs.append_array([Vector2(-1.0, 0.0), Vector2(-1.0, 0.0), Vector2(-1.0, 0.9)])
		indices.append_array([stem, stem + 1, stem + 2])
		var hub := verts.size()
		verts.append(top - Vector3(0.0, 0.006, 0.0))
		uvs.append(Vector2(-1.0, 0.9))
		colors.append(Color(0.75, 0.62, 0.30))
		for p in range(5):
			var pa := float(p) * TAU / 5.0
			verts.append(top + Vector3(cos(pa) * 0.024, 0.008, sin(pa) * 0.024))
			uvs.append(Vector2(-1.0, 1.0))
			colors.append(Color(1.0, 1.0, 1.0))
		for p in range(5):
			indices.append_array([hub, hub + 1 + p, hub + 1 + (p + 1) % 5])

	var arrays := []
	arrays.resize(Mesh.ARRAY_MAX)
	arrays[Mesh.ARRAY_VERTEX] = verts
	arrays[Mesh.ARRAY_TEX_UV] = uvs
	arrays[Mesh.ARRAY_COLOR] = colors
	arrays[Mesh.ARRAY_INDEX] = indices

	var mesh := ArrayMesh.new()
	mesh.add_surface_from_arrays(Mesh.PRIMITIVE_TRIANGLES, arrays)
	mesh.custom_aabb = AABB(Vector3(-1.5, -0.1, -1.5), Vector3(3.0, 0.80, 3.0))
	if grass_material != null:
		mesh.surface_set_material(0, grass_material)
	else:
		var fallback := StandardMaterial3D.new()
		fallback.cull_mode = BaseMaterial3D.CULL_DISABLED
		fallback.vertex_color_use_as_albedo = true
		fallback.roughness = 0.85
		mesh.surface_set_material(0, fallback)
	grass_tuft_mesh = mesh
	return mesh

func _build_track_seg_grid() -> void:
	track_seg_grid.clear()
	var n := track_e.size()
	if n < 2:
		return
	var tmp_buckets: Dictionary = {}
	for i in range(n - 1):
		var e0 := track_e[i]
		var n0 := track_n[i]
		var e1 := track_e[i + 1]
		var n1 := track_n[i + 1]
		var cx0 := floori(minf(e0, e1) / 16.0)
		var cx1 := floori(maxf(e0, e1) / 16.0)
		var cz0 := floori(minf(n0, n1) / 16.0)
		var cz1 := floori(maxf(n0, n1) / 16.0)
		for cx in range(cx0, cx1 + 1):
			for cz in range(cz0, cz1 + 1):
				var key := Vector2i(cx, cz)
				if not tmp_buckets.has(key):
					tmp_buckets[key] = []
				(tmp_buckets[key] as Array).append(i)
	track_seg_grid = tmp_buckets

func _default_surface_width(kind: String) -> float:
	match kind:
		"ASPHALT":
			return 5.0
		"COBBLESTONE":
			return 4.0
		"CONCRETE":
			return 3.5
		"WOOD":
			return 2.5
		"GRASS", "SAND":
			return 2.0
		"DIRT":
			return 1.5
		_:
			return 3.0

func _surface_info_at(dist_m: float) -> Dictionary:
	if track_surfaces.is_empty():
		return {"kind": "ASPHALT", "highway": "tertiary", "half_width": 2.5, "is_urban": false, "is_bridge": false}
	var d := fposmod(dist_m, track_length_m) if (track_loop and track_length_m > 0.0) else clampf(dist_m, 0.0, track_length_m)
	var lo := 0
	var hi := track_surfaces.size() - 1
	while lo < hi:
		var mid := (lo + hi) >> 1
		var s: Dictionary = track_surfaces[mid]
		if float(s.get("toM", 0.0)) <= d:
			lo = mid + 1
		else:
			hi = mid
	var sec: Dictionary = track_surfaces[lo]
	var kind: String = str(sec.get("kind", "UNKNOWN")).to_upper()
	var highway: String = str(sec.get("highway", "")).to_lower()
	var raw_w: Variant = sec.get("widthM", null)
	var width_m := float(raw_w) if ((raw_w is float or raw_w is int) and float(raw_w) > 0.0) else _default_surface_width(kind)
	var is_urban := (
		highway == "residential"
		or highway == "living_street"
		or highway == "pedestrian"
		or highway == "service"
		or kind == "PAVING_STONES"
		or kind == "COBBLESTONE"
	)
	return {
		"kind": kind,
		"highway": highway,
		"half_width": width_m * 0.5,
		"is_urban": is_urban,
		"is_bridge": kind == "WOOD",
	}

func _is_near_other_track(e: float, n: float, cur_dist_m: float, min_gap_m: float) -> bool:
	if track_seg_grid.is_empty():
		return false
	var cx := floori(e / 16.0)
	var cz := floori(n / 16.0)
	for ox in range(cx - 1, cx + 2):
		for oz in range(cz - 1, cz + 2):
			var key := Vector2i(ox, oz)
			if not track_seg_grid.has(key):
				continue
			var segs: Array = track_seg_grid[key]
			for s_raw in segs:
				var s_idx := int(s_raw)
				if s_idx < 0 or s_idx + 1 >= track_e.size() or s_idx + 1 >= track_n.size():
					continue
				var seg_d := (float(s_idx) + 0.5) * track_step_m
				var dd := absf(seg_d - cur_dist_m)
				if track_loop and track_length_m > 0.0:
					dd = minf(dd, track_length_m - dd)
				if dd <= 18.0:
					continue
				var ax := track_e[s_idx]
				var az := track_n[s_idx]
				var bx := track_e[s_idx + 1]
				var bz := track_n[s_idx + 1]
				var d2 := _point_to_seg_dist_sq(e, n, ax, az, bx, bz)
				var other_hw := float(_surface_info_at(seg_d)["half_width"])
				var lim := other_hw + min_gap_m
				if d2 < lim * lim:
					return true
	return false

func _is_near_arch(dist_m: float) -> bool:
	for item in route_arches:
		var arch_d := float((item as Dictionary).get("dist", -1000.0))
		var dd := absf(dist_m - arch_d)
		if track_loop and track_length_m > 0.0:
			dd = minf(dd, track_length_m - dd)
		if dd < 4.5:
			return true
	return absf(dist_m - 25.0) < 4.5

func _point_to_seg_dist_sq(px: float, pz: float, ax: float, az: float, bx: float, bz: float) -> float:
	var dx := bx - ax
	var dz := bz - az
	var l2 := dx * dx + dz * dz
	if l2 <= 1e-8:
		return (px - ax) * (px - ax) + (pz - az) * (pz - az)
	var t := clampf(((px - ax) * dx + (pz - az) * dz) / l2, 0.0, 1.0)
	var qx := ax + dx * t - px
	var qz := az + dz * t - pz
	return qx * qx + qz * qz

# Verteilt das Setzen des Grases auf mehrere Bilder: Eine Kachel braucht am Stueck
# auf dem Telefon mehrere hundert Millisekunden — genau das waere ein Ruckler.
var veg_jobs_active: int = 0
const VEG_SLICE_US: int = 2500
var veg_slice_frame: int = -1
var veg_slice_end_us: int = 0

func _veg_out_of_time() -> bool:
	var frame := Engine.get_process_frames()
	if frame != veg_slice_frame:
		veg_slice_frame = frame
		veg_slice_end_us = Time.get_ticks_usec() + VEG_SLICE_US
	return Time.get_ticks_usec() > veg_slice_end_us

func _spawn_roadside_vegetation(tile_root: Node3D = null, tile_meta: Dictionary = {}) -> void:
	if track_e.size() < 2 or track_length_m < 10.0:
		return
	if grass_tuft_mesh == null:
		_build_grass_tuft_mesh()

	var high_xforms: Array[Transform3D] = []
	var high_customs: Array[Color] = []
	var extra_xforms: Array[Transform3D] = []
	var extra_customs: Array[Color] = []

	if tile_root == null:
		_spawn_corridor_vegetation(high_xforms, high_customs, extra_xforms, extra_customs)
		_create_vegetation_multimesh(arch_root, high_xforms, high_customs, extra_xforms, extra_customs)
		return

	tile_root.set_meta("veg_spawned", true)
	var anchor := _tile_anchor_enu(tile_meta)
	var min_e := anchor.x - VEG_TILE_HALF_M
	var max_e := anchor.x + VEG_TILE_HALF_M
	var min_n := anchor.y - VEG_TILE_HALF_M
	var max_n := anchor.y + VEG_TILE_HALF_M

	var candidates := _collect_tile_candidates(min_e, max_e, min_n, max_n)
	if candidates.is_empty():
		return

	var active_cells := PackedByteArray()
	active_cells.resize(VEG_GRID_CELLS * VEG_GRID_CELLS)
	active_cells.fill(0)
	for cand_raw in candidates:
		var cand: Dictionary = cand_raw
		var lx := float(cand["e"]) - anchor.x
		var lz := anchor.y - float(cand["n"])
		var cx := clampi(int((lx + VEG_TILE_HALF_M) / VEG_CELL_SIZE_M), 0, VEG_GRID_CELLS - 1)
		var cz := clampi(int((lz + VEG_TILE_HALF_M) / VEG_CELL_SIZE_M), 0, VEG_GRID_CELLS - 1)
		active_cells[cz * VEG_GRID_CELLS + cx] = 1

	veg_jobs_active += 1
	var lookup: Dictionary = await _extract_tile_veg_lookup(tile_root, active_cells)
	veg_jobs_active -= 1
	if not is_instance_valid(tile_root) or tile_root.is_queued_for_deletion() or lookup.is_empty():
		return
	var grid_cells: Dictionary = lookup["cells"]
	var terrain_img: Image = lookup["terrain_img"] as Image

	for cand_raw in candidates:
		if _veg_out_of_time():
			veg_jobs_active += 1
			await get_tree().process_frame
			veg_jobs_active -= 1
			if not is_instance_valid(tile_root) or tile_root.is_queued_for_deletion():
				return
		if high_xforms.size() + extra_xforms.size() >= VEG_MAX_TUFTS_PER_TILE:
			break
		var cand: Dictionary = cand_raw
		var e := float(cand["e"])
		var n := float(cand["n"])
		var lx := e - anchor.x
		var lz := anchor.y - n
		var track_ly := float(cand["u"]) - anchor.z
		var cx := clampi(int((lx + VEG_TILE_HALF_M) / VEG_CELL_SIZE_M), 0, VEG_GRID_CELLS - 1)
		var cz := clampi(int((lz + VEG_TILE_HALF_M) / VEG_CELL_SIZE_M), 0, VEG_GRID_CELLS - 1)
		var hit := _query_tile_ground(lx, lz, grid_cells, cz * VEG_GRID_CELLS + cx)
		if not bool(hit["ok"]):
			continue
		var ground_ly := float(hit["y"])
		if absf(ground_ly - track_ly) > 4.5:
			continue

		var station_k := int(cand["k"])
		var band := int(cand["band"])
		var side_idx := int(cand["side_idx"])
		var custom_col := _choose_tuft_custom_color(e, n, station_k, band, side_idx, lx, lz, terrain_img)
		if custom_col.a < -0.5:
			continue
		var sxz := float(cand["sxz"])
		var sy := float(cand["sy"])
		# Der Fleck ist rund 2 m breit: nicht auf Nachbarwege, Wasser oder Haeuser ragen lassen
		var spills := false
		for edge in range(3):
			var ea := float(edge) * TAU / 3.0 + float(station_k)
			var ex := lx + cos(ea) * 0.85 * sxz
			var ez := lz + sin(ea) * 0.85 * sxz
			var ecx := clampi(int((ex + VEG_TILE_HALF_M) / VEG_CELL_SIZE_M), 0, VEG_GRID_CELLS - 1)
			var ecz := clampi(int((ez + VEG_TILE_HALF_M) / VEG_CELL_SIZE_M), 0, VEG_GRID_CELLS - 1)
			var ecell := ecz * VEG_GRID_CELLS + ecx
			if grid_cells.has(ecell) and not bool(_query_tile_ground(ex, ez, grid_cells, ecell)["ok"]):
				spills = true
				break
		if spills:
			continue
		var xform := _build_tuft_transform(lx, ground_ly - 0.025, lz, station_k, band, side_idx, sxz, sy, hit["n"])
		if _veg_hash01(station_k, band, side_idx + 911) < 0.88:
			high_xforms.append(xform)
			high_customs.append(custom_col)
		else:
			extra_xforms.append(xform)
			extra_customs.append(custom_col)

	_create_vegetation_multimesh(tile_root, high_xforms, high_customs, extra_xforms, extra_customs)

func _spawn_corridor_vegetation(
	high_xforms: Array[Transform3D],
	high_customs: Array[Color],
	extra_xforms: Array[Transform3D],
	extra_customs: Array[Color],
) -> void:
	var max_k := int(floorf((track_length_m - 0.5) / VEG_TEST_STEP_M))
	for k in range(max_k + 1):
		if high_xforms.size() + extra_xforms.size() >= VEG_MAX_TEST_TUFTS:
			break
		var d := float(k) * VEG_TEST_STEP_M
		if _is_near_arch(d):
			continue
		var surf := _surface_info_at(d)
		if bool(surf["is_bridge"]):
			continue
		var hw := float(surf["half_width"])
		var pose := _pose_at(d)
		var pos: Vector3 = pose["pos"]
		var heading_deg := float(pose["heading"])
		var right_e := cos(deg_to_rad(heading_deg))
		var right_n := -sin(deg_to_rad(heading_deg))
		var fwd_e := sin(deg_to_rad(heading_deg))
		var fwd_n := cos(deg_to_rad(heading_deg))

		for side_idx in range(2):
			var side_sign := -1.0 if side_idx == 0 else 1.0
			for band in range(2):
				var p_keep := 0.86 if band == 0 else 0.72
				if _veg_hash01(k, band, side_idx + 17) > p_keep:
					continue
				var off_lo := 1.25 if band == 0 else 2.55
				var off_hi := 2.50 if band == 0 else 4.45
				var lat := hw + lerpf(off_lo, off_hi, _veg_hash01(k, band, side_idx + 53))
				var jit_fwd := (_veg_hash01(k, band, side_idx + 97) - 0.5) * 1.1
				var cand_e := pos.x + right_e * (side_sign * lat) + fwd_e * jit_fwd
				var cand_n := -pos.z + right_n * (side_sign * lat) + fwd_n * jit_fwd
				if _is_near_other_track(cand_e, cand_n, d, 1.05):
					continue
				var sxz := lerpf(0.80, 1.32, _veg_hash01(k, band, side_idx + 151))
				var sy := lerpf(0.74, 1.42, _veg_hash01(k, band, side_idx + 193))
				var custom_col := _choose_tuft_custom_color(cand_e, cand_n, k, band, side_idx, 0.0, 0.0, null)
				var xform := _build_tuft_transform(cand_e, pos.y - 0.025, -cand_n, k, band, side_idx, sxz, sy)
				if _veg_hash01(k, band, side_idx + 911) < 0.88:
					high_xforms.append(xform)
					high_customs.append(custom_col)
				else:
					extra_xforms.append(xform)
					extra_customs.append(custom_col)

func _collect_tile_candidates(min_e: float, max_e: float, min_n: float, max_n: float) -> Array:
	var out: Array = []
	if track_seg_grid.is_empty():
		return out
	var cx0 := floori((min_e - 14.0) / 16.0)
	var cx1 := floori((max_e + 14.0) / 16.0)
	var cz0 := floori((min_n - 14.0) / 16.0)
	var cz1 := floori((max_n + 14.0) / 16.0)
	var seg_set: Dictionary = {}
	for cx in range(cx0, cx1 + 1):
		for cz in range(cz0, cz1 + 1):
			var key := Vector2i(cx, cz)
			if track_seg_grid.has(key):
				var arr: Array = track_seg_grid[key]
				for idx_raw in arr:
					seg_set[int(idx_raw)] = true
	if seg_set.is_empty():
		return out

	var seg_ids := seg_set.keys()
	seg_ids.sort()
	var max_k_limit := int(floorf((track_length_m - 0.3) / VEG_STATION_STEP_M))
	var seen_k: Dictionary = {}

	for s_raw in seg_ids:
		var seg_i := int(s_raw)
		var d0 := float(seg_i) * track_step_m
		var d1 := minf(float(seg_i + 1) * track_step_m, track_length_m)
		var k_start := maxi(0, int(ceilf(d0 / VEG_STATION_STEP_M)))
		var k_end := mini(max_k_limit, int(floorf(d1 / VEG_STATION_STEP_M)))
		for k in range(k_start, k_end + 1):
			if seen_k.has(k):
				continue
			seen_k[k] = true
			var d := float(k) * VEG_STATION_STEP_M
			if _is_near_arch(d):
				continue
			var surf := _surface_info_at(d)
			if bool(surf["is_bridge"]):
				continue
			var hw := float(surf["half_width"])
			var is_urban := bool(surf["is_urban"])
			var pose := _pose_at(d)
			var pos: Vector3 = pose["pos"]
			var heading_deg := float(pose["heading"])
			var right_e := cos(deg_to_rad(heading_deg))
			var right_n := -sin(deg_to_rad(heading_deg))
			var fwd_e := sin(deg_to_rad(heading_deg))
			var fwd_n := cos(deg_to_rad(heading_deg))

			for side_idx in range(2):
				var side_sign := -1.0 if side_idx == 0 else 1.0
				for band in range(4):
					var prob: float
					var off_lo: float
					var off_hi: float
					if is_urban:
						if band == 3:
							continue
						prob = 0.44 if band == 0 else (0.36 if band == 1 else 0.26)
						off_lo = 1.85 if band == 0 else (2.65 if band == 1 else 3.60)
						off_hi = 2.65 if band == 0 else (3.60 if band == 1 else 4.50)
					else:
						# Am Belag schmale Flecken an jeder Station, weiter aussen grosse versetzt
						if band > 0 and (k + band) % 2 != 0:
							continue
						prob = [1.0, 0.98, 0.94, 0.86][band]
						off_lo = [0.50, 1.45, 3.10, 5.10][band]
						off_hi = [0.68, 1.95, 3.90, 6.30][band]
					if _veg_hash01(k, band, side_idx + 17) > prob:
						continue
					var lat := hw + lerpf(off_lo, off_hi, _veg_hash01(k, band, side_idx + 53))
					var jit_fwd := (_veg_hash01(k, band, side_idx + 97) - 0.5) * 0.95
					var cand_e := pos.x + right_e * (side_sign * lat) + fwd_e * jit_fwd
					var cand_n := -pos.z + right_n * (side_sign * lat) + fwd_n * jit_fwd
					if cand_e < min_e or cand_e >= max_e or cand_n < min_n or cand_n >= max_n:
						continue
					if _is_near_other_track(cand_e, cand_n, d, 1.05):
						continue
					var clump := 0.88 + 0.24 * sin(cand_e * 0.085) * cos(cand_n * 0.075)
					var sxz := lerpf(0.90, 1.18, _veg_hash01(k, band, side_idx + 151)) * (0.50 if band == 0 else 1.0)
					var sy := lerpf(0.75, 1.30, _veg_hash01(k, band, side_idx + 193)) * clump * (0.62 if band == 0 else (0.90 if band == 1 else 1.12))
					out.append({
						"e": cand_e,
						"n": cand_n,
						"u": pos.y,
						"k": k,
						"band": band,
						"side_idx": side_idx,
						"sxz": sxz,
						"sy": sy,
					})
	return out

func _build_tuft_transform(
	lx: float,
	ly: float,
	lz: float,
	station_k: int,
	band: int,
	side_idx: int,
	scale_xz: float,
	scale_y: float,
	ground_n: Vector3 = Vector3.UP,
) -> Transform3D:
	var yaw := _veg_hash01(station_k, band, side_idx + 241) * TAU
	var basis := Basis(Quaternion(Vector3.UP, ground_n.normalized())) * Basis(Vector3.UP, yaw) * Basis.from_scale(Vector3(scale_xz, scale_y, scale_xz))
	return Transform3D(basis, Vector3(lx, ly, lz))

func _choose_tuft_custom_color(
	e: float,
	n: float,
	station_k: int,
	band: int,
	side_idx: int,
	lx: float,
	lz: float,
	terrain_img: Image,
) -> Color:
	# Liefert die lineare Bodenfarbe unter dem Bueschel; der Shader hellt die Spitzen auf.
	var r_flower := _veg_hash01(station_k, band, side_idx + 503)
	var r_shade := _veg_hash01(station_k, band, side_idx + 607)
	var ground := Vector3(0.062, 0.090, 0.026)
	if terrain_img != null:
		var img_w := terrain_img.get_width()
		var img_h := terrain_img.get_height()
		if img_w > 0 and img_h > 0:
			var u := clampf((lx + VEG_TILE_HALF_M) / (VEG_TILE_HALF_M * 2.0), 0.0, 1.0)
			var v := clampf((lz + VEG_TILE_HALF_M) / (VEG_TILE_HALF_M * 2.0), 0.0, 1.0)
			var gc := terrain_img.get_pixel(clampi(int(u * float(img_w - 1)), 0, img_w - 1), clampi(int(v * float(img_h - 1)), 0, img_h - 1))
			var mx := maxf(gc.r, maxf(gc.g, gc.b))
			var mn := minf(gc.r, minf(gc.g, gc.b))
			var sat := (mx - mn) / maxf(mx, 0.01)
			var lum := gc.r * 0.2126 + gc.g * 0.7152 + gc.b * 0.0722
			# Graue Plaetze und Kieshoefe duenn bewachsen
			if sat < 0.065 and lum > 0.28 and band < 2 and r_shade > 0.32:
				return Color(0.0, 0.0, 0.0, -1.0)
			# Bodenton wie `ts_natural_albedo` im Shader, etwas zum Gruen gezogen
			var lin := gc.srgb_to_linear()
			var ll := lin.r * 0.2126 + lin.g * 0.7152 + lin.b * 0.0722
			var green := smoothstep(0.02, 0.22, (lin.g - maxf(lin.r, lin.b)) / maxf(lin.g, 0.002))
			var r := minf(lin.r, lin.g * lerpf(1.30, 0.74, green))
			var b := clampf(lin.b, lin.g * 0.27 * green, lin.g * 0.60)
			var target := ll / (1.0 + lerpf(2.2, 5.5, green) * ll) * lerpf(0.86, 0.66, green) + 0.006
			ground = Vector3(r, lin.g, b) * (target / maxf(r * 0.2126 + lin.g * 0.7152 + b * 0.0722, 0.001))
			ground = ground.lerp(Vector3(0.060, 0.088, 0.026), lerpf(0.72, 0.15, green))
	ground *= lerpf(0.90, 1.14, r_shade)
	var patch := 0.5 + 0.5 * sin(e * 0.21 + sin(n * 0.17) * 2.0)
	ground.x *= lerpf(0.92, 1.16, patch)

	# Blumen wachsen in Gruppen
	var flower_code := 0.0
	var colony := sin(e * 0.13 + 1.7) * sin(n * 0.11 + 0.6)
	if r_flower < clampf(colony * 0.75, 0.02, 0.5):
		flower_code = clampf(0.16 + 0.8 * (0.5 + 0.5 * sin(e * 0.05 + n * 0.043)) + (r_shade - 0.5) * 0.12, 0.12, 0.98)
	return Color(ground.x, ground.y, ground.z, flower_code)

func _extract_tile_veg_lookup(tile_root: Node3D, active_cells: PackedByteArray) -> Dictionary:
	var cells: Dictionary = {}
	var terrain_img: Image = null
	var meshes: Array = []
	_collect_tile_veg_meshes(tile_root, meshes)

	for item in meshes:
		if _veg_out_of_time():
			await get_tree().process_frame
			if not is_instance_valid(tile_root) or tile_root.is_queued_for_deletion():
				return {}
		if item == null or not is_instance_valid(item) or not (item is MeshInstance3D):
			continue
		var mi: MeshInstance3D = item as MeshInstance3D
		var mesh := mi.mesh
		if mesh == null:
			continue
		var nlow := mi.name.to_lower()
		var is_terrain := ("terrain" in nlow) and not ("terrain_sub_" in nlow)
		var is_buildings := "building" in nlow
		var is_roads := "road" in nlow
		var is_water := "water" in nlow
		var is_route := "route" in nlow
		if not (is_terrain or is_buildings or is_roads or is_water or is_route):
			continue

		var rel_xf := _relative_transform_to(mi, tile_root)
		var has_xf := rel_xf != Transform3D.IDENTITY

		for s in range(mesh.get_surface_count()):
			if mesh.surface_get_primitive_type(s) != Mesh.PRIMITIVE_TRIANGLES:
				continue
			var tri_kind := 0 # 0 = terrain, 1 = block, 2 = verge
			var pad_m := 0.0
			if is_terrain:
				tri_kind = 0
				if terrain_img == null:
					var t_mat := mesh.surface_get_material(s)
					if t_mat is StandardMaterial3D and (t_mat as StandardMaterial3D).albedo_texture != null:
						var img_cand := (t_mat as StandardMaterial3D).albedo_texture.get_image()
						if img_cand != null and not img_cand.is_compressed() and img_cand.get_width() > 0:
							terrain_img = img_cand
			elif is_buildings:
				tri_kind = 1
				pad_m = 0.30
			elif is_roads or is_water:
				tri_kind = 1
			elif is_route:
				var r_mat := mesh.surface_get_material(s)
				var mname := r_mat.resource_name.to_lower() if r_mat != null else ""
				if "verge" in mname and not ("sidewalk" in mname):
					tri_kind = 2
				elif "fringe" in mname:
					continue
				else:
					tri_kind = 1

			var arrays := mesh.surface_get_arrays(s)
			if arrays.is_empty() or arrays.size() <= Mesh.ARRAY_VERTEX:
				continue
			var raw_verts: Variant = arrays[Mesh.ARRAY_VERTEX]
			if not (raw_verts is PackedVector3Array):
				continue
			var verts: PackedVector3Array = raw_verts
			if verts.is_empty():
				continue
			var raw_idx: Variant = arrays[Mesh.ARRAY_INDEX] if arrays.size() > Mesh.ARRAY_INDEX else null
			var has_idx: bool = (raw_idx is PackedInt32Array) and (raw_idx as PackedInt32Array).size() >= 3
			var indices: PackedInt32Array = raw_idx if has_idx else PackedInt32Array()
			var tri_total := indices.size() if has_idx else verts.size()

			var k := 0
			while k + 2 < tri_total:
				var i0 := indices[k] if has_idx else k
				var i1 := indices[k + 1] if has_idx else (k + 1)
				var i2 := indices[k + 2] if has_idx else (k + 2)
				k += 3
				if (k & 63) < 3 and _veg_out_of_time():
					await get_tree().process_frame
					if not is_instance_valid(tile_root) or tile_root.is_queued_for_deletion():
						return {}
				if i0 < 0 or i1 < 0 or i2 < 0 or i0 >= verts.size() or i1 >= verts.size() or i2 >= verts.size():
					continue

				var v0 := (rel_xf * verts[i0]) if has_xf else verts[i0]
				var v1 := (rel_xf * verts[i1]) if has_xf else verts[i1]
				var v2 := (rel_xf * verts[i2]) if has_xf else verts[i2]

				var v01x := v1.x - v0.x
				var v01z := v1.z - v0.z
				var v02x := v2.x - v0.x
				var v02z := v2.z - v0.z
				var area2 := v01x * v02z - v02x * v01z
				if absf(area2) < 1e-4:
					continue

				var minx := minf(v0.x, minf(v1.x, v2.x)) - pad_m
				var maxx := maxf(v0.x, maxf(v1.x, v2.x)) + pad_m
				var minz := minf(v0.z, minf(v1.z, v2.z)) - pad_m
				var maxz := maxf(v0.z, maxf(v1.z, v2.z)) + pad_m

				var cx0 := clampi(int((minx + VEG_TILE_HALF_M) / VEG_CELL_SIZE_M), 0, VEG_GRID_CELLS - 1)
				var cx1 := clampi(int((maxx + VEG_TILE_HALF_M) / VEG_CELL_SIZE_M), 0, VEG_GRID_CELLS - 1)
				var cz0 := clampi(int((minz + VEG_TILE_HALF_M) / VEG_CELL_SIZE_M), 0, VEG_GRID_CELLS - 1)
				var cz1 := clampi(int((maxz + VEG_TILE_HALF_M) / VEG_CELL_SIZE_M), 0, VEG_GRID_CELLS - 1)

				var ny := 1.0
				if tri_kind == 0:
					var cross_v := (v1 - v0).cross(v2 - v0)
					ny = absf(cross_v.y) / maxf(cross_v.length(), 1e-5)

				var entry: Array = [v0, v1, v2, area2, tri_kind, pad_m, ny]
				for cz in range(cz0, cz1 + 1):
					for cx in range(cx0, cx1 + 1):
						var cidx := cz * VEG_GRID_CELLS + cx
						if cidx < 0 or cidx >= active_cells.size() or active_cells[cidx] == 0:
							continue
						if not cells.has(cidx):
							cells[cidx] = []
						(cells[cidx] as Array).append(entry)

	return {"cells": cells, "terrain_img": terrain_img}

func _collect_tile_veg_meshes(node: Node, out: Array, depth: int = 0) -> void:
	if node == null or not is_instance_valid(node) or depth > 24:
		return
	if node is MeshInstance3D:
		var mi := node as MeshInstance3D
		if not (mi.name.begins_with("x_tree") or mi.name.begins_with("terrain_sub_")):
			out.append(mi)
	for c in node.get_children():
		_collect_tile_veg_meshes(c, out, depth + 1)

func _relative_transform_to(node: Node3D, root: Node3D) -> Transform3D:
	var xf := Transform3D.IDENTITY
	var cur: Node = node
	var steps := 0
	while cur != null and is_instance_valid(cur) and cur != root and steps < 32:
		if cur is Node3D:
			xf = (cur as Node3D).transform * xf
		cur = cur.get_parent()
		steps += 1
	return xf

func _query_tile_ground(lx: float, lz: float, grid_cells: Dictionary, cell_idx: int) -> Dictionary:
	if not grid_cells.has(cell_idx):
		return {"ok": false, "y": 0.0}
	var tris: Array = grid_cells[cell_idx]
	var terrain_hit := false
	var terrain_y := 0.0
	var terrain_ny := 1.0
	var verge_hit := false
	var verge_y := -1e9
	var terrain_n := Vector3.UP
	var verge_n := Vector3.UP

	for tri_raw in tris:
		var tri: Array = tri_raw
		var v0: Vector3 = tri[0]
		var v1: Vector3 = tri[1]
		var v2: Vector3 = tri[2]
		var area2 := float(tri[3])
		var kind := int(tri[4])
		var pad_m := float(tri[5])

		var v01x := v1.x - v0.x
		var v01z := v1.z - v0.z
		var v02x := v2.x - v0.x
		var v02z := v2.z - v0.z
		var dx := lx - v0.x
		var dz := lz - v0.z
		var inv_a := 1.0 / area2
		var u := (dx * v02z - v02x * dz) * inv_a
		var v := (v01x * dz - dx * v01z) * inv_a
		var w := 1.0 - u - v

		var inside := (u >= -0.002 and v >= -0.002 and w >= -0.002)
		if not inside and pad_m > 0.0:
			var pad_sq := pad_m * pad_m
			if (
				_point_to_seg_dist_sq(lx, lz, v0.x, v0.z, v1.x, v1.z) <= pad_sq
				or _point_to_seg_dist_sq(lx, lz, v1.x, v1.z, v2.x, v2.z) <= pad_sq
				or _point_to_seg_dist_sq(lx, lz, v2.x, v2.z, v0.x, v0.z) <= pad_sq
			):
				inside = true
		if not inside:
			continue

		if kind == 1:
			return {"ok": false, "y": 0.0}
		var ty := w * v0.y + u * v1.y + v * v2.y
		if kind == 0:
			terrain_hit = true
			terrain_y = ty
			terrain_ny = float(tri[6])
			terrain_n = (v1 - v0).cross(v2 - v0)
		elif kind == 2:
			verge_hit = true
			if ty > verge_y:
				verge_y = ty
				verge_n = (v1 - v0).cross(v2 - v0)

	if not terrain_hit and not verge_hit:
		return {"ok": false, "y": 0.0}
	if terrain_hit and terrain_ny < 0.58:
		return {"ok": false, "y": 0.0}
	var final_y := maxf(terrain_y, verge_y) if (terrain_hit and verge_hit) else (terrain_y if terrain_hit else verge_y)
	var gn := verge_n if verge_hit and verge_y >= final_y - 0.001 else terrain_n
	return {"ok": true, "y": final_y, "n": (gn if gn.y >= 0.0 else -gn).normalized()}

# Je 64-m-Feld ein MultiMesh: So bleiben ferne Flecken ganz aus dem Vertexdurchlauf.
const VEG_CHUNK_M: float = 64.0

func _create_vegetation_multimesh(
	parent: Node3D,
	high_xforms: Array[Transform3D],
	high_customs: Array[Color],
	extra_xforms: Array[Transform3D],
	extra_customs: Array[Color],
) -> void:
	if parent == null or not is_instance_valid(parent):
		return
	var chunks: Dictionary = {}
	for tier in range(2):
		var xforms: Array[Transform3D] = high_xforms if tier == 0 else extra_xforms
		var customs: Array[Color] = high_customs if tier == 0 else extra_customs
		for i in range(xforms.size()):
			var o := xforms[i].origin
			var key := Vector2i(floori(o.x / VEG_CHUNK_M), floori(o.z / VEG_CHUNK_M))
			if not chunks.has(key):
				chunks[key] = {"x": [], "c": [], "high": 0}
			var chunk: Dictionary = chunks[key]
			chunk["x"].append(xforms[i])
			chunk["c"].append(customs[i])
			if tier == 0:
				chunk["high"] = int(chunk["high"]) + 1

	for key in chunks.keys():
		var chunk: Dictionary = chunks[key]
		var xs: Array = chunk["x"]
		var cs: Array = chunk["c"]
		var center: Vector3 = (xs[0] as Transform3D).origin
		center.x = (float((key as Vector2i).x) + 0.5) * VEG_CHUNK_M
		center.z = (float((key as Vector2i).y) + 0.5) * VEG_CHUNK_M

		var mm := MultiMesh.new()
		mm.transform_format = MultiMesh.TRANSFORM_3D
		mm.use_colors = true # ohne Instanzfarbe liefert gl_compatibility COLOR = 0
		mm.use_custom_data = true
		mm.mesh = grass_tuft_mesh
		mm.instance_count = xs.size()
		for i in range(xs.size()):
			var xf: Transform3D = xs[i]
			xf.origin -= center
			mm.set_instance_transform(i, xf)
			mm.set_instance_color(i, Color.WHITE)
			mm.set_instance_custom_data(i, cs[i])

		var mmi := MultiMeshInstance3D.new()
		mmi.name = "roadside_vegetation"
		mmi.multimesh = mm
		mmi.position = center
		mmi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
		mmi.visibility_range_end = 85.0 + 12.0 + VEG_CHUNK_M * 0.75
		var entry := {
			"mmi": mmi,
			"owner": parent,
			"high_count": int(chunk["high"]),
			"full_count": xs.size(),
		}
		mm.visible_instance_count = 0 if vegetation_quality == 0 else (int(chunk["high"]) if vegetation_quality == 1 else -1)
		mmi.visible = vegetation_quality > 0
		parent.add_child(mmi)
		vegetation_nodes.append(entry)

func _add_arch_crowd_and_flags(arch: Node3D, dist_m: float, accent: Color, mat_pole: StandardMaterial3D, pillar_half_x: float = 3.1) -> void:
	var pole_mesh := CylinderMesh.new()
	pole_mesh.top_radius = 0.035
	pole_mesh.bottom_radius = 0.045
	pole_mesh.height = 1.6

	var flag_mesh := BoxMesh.new()
	flag_mesh.size = Vector3(0.95, 0.56, 0.03)

	var alt_col := Color(0.96, 0.24, 0.26) if accent.r < 0.5 else Color(0.14, 0.78, 0.96)
	var flag_cols: Array[Color] = [accent, alt_col]
	for idx in range(2):
		var side := -1.0 if idx == 0 else 1.0
		var pole := MeshInstance3D.new()
		pole.mesh = pole_mesh
		pole.material_override = mat_pole
		pole.position = Vector3(side * pillar_half_x, 5.35, 0.0)
		arch.add_child(pole)

		var fmat := StandardMaterial3D.new()
		fmat.albedo_color = flag_cols[idx]
		fmat.roughness = 0.72
		fmat.emission_enabled = true
		fmat.emission = flag_cols[idx]
		fmat.emission_energy_multiplier = 0.35

		var flag_pivot := Node3D.new()
		flag_pivot.position = Vector3(side * pillar_half_x, 5.82, 0.0)
		var flag_mi := MeshInstance3D.new()
		flag_mi.mesh = flag_mesh
		flag_mi.material_override = fmat
		flag_mi.position = Vector3(side * 0.475, 0.0, 0.0)
		flag_pivot.add_child(flag_mi)
		arch.add_child(flag_pivot)
		animated_flags.append({ "node": flag_pivot, "phase": dist_m * 0.013 + float(idx) * 1.8 })

	# 4 stylized cheering spectators flanking the pillars
	var leg_mesh := BoxMesh.new()
	leg_mesh.size = Vector3(0.28, 0.78, 0.20)
	var torso_mesh := CapsuleMesh.new()
	torso_mesh.radius = 0.16
	torso_mesh.height = 0.58
	var head_mesh := SphereMesh.new()
	head_mesh.radius = 0.125
	head_mesh.height = 0.25
	var arm_mesh := CapsuleMesh.new()
	arm_mesh.radius = 0.045
	arm_mesh.height = 0.48

	var pants_mat := StandardMaterial3D.new()
	pants_mat.albedo_color = Color(0.16, 0.18, 0.24)
	pants_mat.roughness = 0.88
	var head_mat := StandardMaterial3D.new()
	head_mat.albedo_color = Color(0.86, 0.68, 0.54)
	head_mat.roughness = 0.72
	var jacket_cols: Array[Color] = [
		Color(0.96, 0.42, 0.12),
		Color(0.14, 0.68, 0.96),
		Color(0.96, 0.80, 0.16),
		Color(0.88, 0.22, 0.56),
	]
	var offsets: Array[Vector3] = [
		Vector3(-(pillar_half_x + 0.75), 0.0, -0.55),
		Vector3(-(pillar_half_x + 1.35), 0.0, 0.50),
		Vector3(pillar_half_x + 0.75, 0.0, -0.55),
		Vector3(pillar_half_x + 1.35, 0.0, 0.50),
	]
	for i in range(4):
		var spec := Node3D.new()
		var pos: Vector3 = offsets[i]
		spec.position = pos
		var side_sign := -1.0 if pos.x < 0.0 else 1.0
		spec.rotation.y = deg_to_rad(-side_sign * 110.0)

		var jmat := StandardMaterial3D.new()
		jmat.albedo_color = jacket_cols[i]
		jmat.roughness = 0.78

		var legs := MeshInstance3D.new()
		legs.mesh = leg_mesh
		legs.material_override = pants_mat
		legs.position = Vector3(0.0, 0.39, 0.0)
		spec.add_child(legs)

		var torso := MeshInstance3D.new()
		torso.mesh = torso_mesh
		torso.material_override = jmat
		torso.position = Vector3(0.0, 1.02, 0.0)
		spec.add_child(torso)

		var head := MeshInstance3D.new()
		head.mesh = head_mesh
		head.material_override = head_mat
		head.position = Vector3(0.0, 1.46, 0.0)
		spec.add_child(head)

		for arm_side in [-1.0, 1.0]:
			var arm := MeshInstance3D.new()
			arm.mesh = arm_mesh
			arm.material_override = jmat
			arm.position = Vector3(float(arm_side) * 0.24, 1.38, 0.0)
			arm.rotation_degrees = Vector3(0.0, 0.0, -float(arm_side) * 32.0)
			spec.add_child(arm)

		arch.add_child(spec)

func _prune_animated_flags() -> void:
	var alive: Array = []
	for item in animated_flags:
		var f: Dictionary = item as Dictionary
		var fn_raw: Variant = f.get("node", null)
		if fn_raw != null and is_instance_valid(fn_raw) and fn_raw is Node3D and not (fn_raw as Node3D).is_queued_for_deletion():
			alive.append(f)
	animated_flags = alive

func _update_flags() -> void:
	var needs_prune: bool = false
	for item in animated_flags:
		var f: Dictionary = item
		var fn_raw: Variant = f.get("node", null)
		if fn_raw != null and is_instance_valid(fn_raw) and fn_raw is Node3D:
			var fn: Node3D = fn_raw as Node3D
			var phase: float = float(f.get("phase", 0.0))
			fn.rotation.y = sin(anim_time * 4.2 + phase) * 0.28
			fn.rotation.z = cos(anim_time * 2.9 + phase) * 0.08
		else:
			needs_prune = true
	if needs_prune:
		_prune_animated_flags()

func _build_fallback_rider(parent: Node3D, jersey_color: Color, translucent: bool) -> void:
	if translucent:
		var gmat := _make_ghost_hologram_material()
		var frame := MeshInstance3D.new()
		var fm := BoxMesh.new()
		fm.size = Vector3(0.12, 0.55, 1.15)
		frame.mesh = fm
		frame.material_override = gmat
		frame.position = Vector3(0.0, 0.55, 0.0)
		frame.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
		parent.add_child(frame)
		var torso := MeshInstance3D.new()
		var bm := CapsuleMesh.new()
		bm.radius = 0.17
		bm.height = 0.60
		torso.mesh = bm
		torso.material_override = gmat
		torso.position = Vector3(0.0, 1.22, -0.05)
		torso.rotation_degrees = Vector3(38.0, 0.0, 0.0)
		torso.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
		parent.add_child(torso)
		return
	var mat_kit := StandardMaterial3D.new()
	mat_kit.albedo_color = jersey_color
	mat_kit.roughness = 0.65
	var mat_dark := StandardMaterial3D.new()
	mat_dark.albedo_color = Color(0.10, 0.11, 0.13, 1.0)
	var frame := MeshInstance3D.new()
	var fm := BoxMesh.new()
	fm.size = Vector3(0.12, 0.55, 1.15)
	frame.mesh = fm
	frame.material_override = mat_dark
	frame.position = Vector3(0.0, 0.55, 0.0)
	parent.add_child(frame)
	var torso := MeshInstance3D.new()
	var bm := CapsuleMesh.new()
	bm.radius = 0.17
	bm.height = 0.60
	torso.mesh = bm
	torso.material_override = mat_kit
	torso.position = Vector3(0.0, 1.22, -0.05)
	torso.rotation_degrees = Vector3(38.0, 0.0, 0.0)
	parent.add_child(torso)

func _setup_bike_lights(parent: Node3D) -> void:
	headlight = SpotLight3D.new()
	headlight.light_color = Color(1.0, 0.96, 0.86)
	headlight.light_energy = 13.0
	headlight.spot_range = 55.0
	headlight.spot_angle = 40.0
	headlight.spot_angle_attenuation = 2.4 # weicher Kegelrand statt Scheibe
	headlight.spot_attenuation = 0.25 # nahe am Rad nicht ueberstrahlen
	headlight.position = Vector3(0.0, 0.96, 0.56)
	headlight.rotation_degrees = Vector3(-5.0, 180.0, 0.0)
	headlight.visible = false
	parent.add_child(headlight)
	bike_light_nodes.append(headlight)

	var front_lens := MeshInstance3D.new()
	var flm := SphereMesh.new()
	flm.radius = 0.032
	flm.height = 0.064
	front_lens.mesh = flm
	var front_mat := StandardMaterial3D.new()
	front_mat.albedo_color = Color(1.0, 0.98, 0.90)
	front_mat.emission_enabled = true
	front_mat.emission = Color(1.0, 0.96, 0.85)
	front_mat.emission_energy_multiplier = 5.0
	front_lens.material_override = front_mat
	front_lens.position = Vector3(0.0, 0.96, 0.54)
	front_lens.visible = false
	parent.add_child(front_lens)
	bike_light_nodes.append(front_lens)
	bike_light_mats.append({ "mat": front_mat, "peak": 5.0 })

	taillight = OmniLight3D.new()
	taillight.light_color = Color(1.0, 0.12, 0.10)
	taillight.light_energy = 0.16
	taillight.omni_range = 3.2
	taillight.position = Vector3(0.0, 0.88, -0.58)
	taillight.visible = false
	parent.add_child(taillight)
	bike_light_nodes.append(taillight)
	_attach_taillight_lens(parent)

# Dunkler Kontakt unter den Reifen: der Sonnenschatten allein laesst das Rad schweben.
func _attach_contact_shadow(parent: Node3D) -> void:
	var ramp := Gradient.new()
	ramp.set_color(0, Color(0.0, 0.0, 0.0, 0.62))
	ramp.set_color(1, Color(0.0, 0.0, 0.0, 0.0))
	var tex := GradientTexture2D.new()
	tex.gradient = ramp
	tex.width = 64
	tex.height = 64
	tex.fill = GradientTexture2D.FILL_RADIAL
	tex.fill_from = Vector2(0.5, 0.5)
	tex.fill_to = Vector2(1.0, 0.5)
	var mat := StandardMaterial3D.new()
	mat.albedo_texture = tex
	mat.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	mat.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	# Breiter weicher Schatten unter dem Rad, dazu je Reifen ein enger dunkler Fleck
	for spec in [[0.0, 0.50, 1.95, 0.012], [0.50, 0.13, 0.46, 0.016], [-0.50, 0.13, 0.46, 0.016]]:
		var quad := PlaneMesh.new()
		quad.size = Vector2(float(spec[1]), float(spec[2]))
		quad.material = mat
		var mi := MeshInstance3D.new()
		mi.mesh = quad
		mi.position = Vector3(0.0, float(spec[3]), float(spec[0]))
		mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
		parent.add_child(mi)

func _attach_taillight_lens(parent: Node3D) -> void:
	var rear_lens := MeshInstance3D.new()
	var rlm := BoxMesh.new()
	rlm.size = Vector3(0.036, 0.055, 0.024)
	rear_lens.mesh = rlm
	var rear_mat := StandardMaterial3D.new()
	rear_mat.albedo_color = Color(1.0, 0.12, 0.10)
	rear_mat.emission_enabled = true
	rear_mat.emission = Color(1.0, 0.10, 0.08)
	rear_mat.emission_energy_multiplier = 4.6
	rear_lens.material_override = rear_mat
	rear_lens.position = Vector3(0.0, 0.88, -0.55)
	rear_lens.visible = false
	parent.add_child(rear_lens)
	bike_light_nodes.append(rear_lens)
	bike_light_mats.append({ "mat": rear_mat, "peak": 4.6 })

func _build_holo_beacon(color: Color) -> Node3D:
	var root := Node3D.new()
	var mat := StandardMaterial3D.new()
	mat.albedo_color = color
	mat.emission_enabled = true
	mat.emission = color
	mat.emission_energy_multiplier = 2.6
	mat.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA

	var crystal := MeshInstance3D.new()
	var cm := BoxMesh.new()
	cm.size = Vector3(0.30, 0.44, 0.30)
	crystal.mesh = cm
	crystal.material_override = mat
	crystal.position = Vector3(0.0, 2.72, 0.0)
	root.add_child(crystal)

	var beam := MeshInstance3D.new()
	var bm := CylinderMesh.new()
	bm.top_radius = 0.04
	bm.bottom_radius = 0.04
	bm.height = 1.9
	beam.mesh = bm
	beam.material_override = mat
	beam.position = Vector3(0.0, 2.85, 0.0)
	root.add_child(beam)
	return root

func _make_label3d(text_val: String, color: Color, height_y: float) -> Label3D:
	var lbl := Label3D.new()
	lbl.text = text_val
	lbl.modulate = color
	lbl.billboard = BaseMaterial3D.BILLBOARD_ENABLED
	lbl.font_size = 38
	lbl.outline_size = 8
	lbl.pixel_size = 0.0040
	lbl.position = Vector3(0.0, height_y, 0.0)
	return lbl

func _setup_particles() -> void:
	draft_particles = GPUParticles3D.new()
	draft_particles.amount = 24
	draft_particles.lifetime = 0.45
	draft_particles.emitting = false
	draft_particles.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	var pm := ParticleProcessMaterial.new()
	pm.emission_shape = ParticleProcessMaterial.EMISSION_SHAPE_BOX
	pm.emission_box_extents = Vector3(0.42, 0.42, 0.35)
	pm.direction = Vector3(0.0, 0.0, -1.0)
	pm.spread = 5.0
	pm.initial_velocity_min = 6.0
	pm.initial_velocity_max = 10.0
	pm.gravity = Vector3.ZERO
	draft_particles.process_material = pm
	var streak := BoxMesh.new()
	streak.size = Vector3(0.025, 0.025, 0.65)
	var draft_mat := StandardMaterial3D.new()
	draft_mat.albedo_color = Color(0.65, 0.92, 1.0, 0.55)
	draft_mat.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	draft_mat.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	streak.material = draft_mat
	draft_particles.draw_pass_1 = streak
	add_child(draft_particles)

	confetti_particles = GPUParticles3D.new()
	confetti_particles.amount = 48
	confetti_particles.lifetime = 1.6
	confetti_particles.one_shot = true
	confetti_particles.emitting = false
	var cm := ParticleProcessMaterial.new()
	cm.direction = Vector3(0.0, 1.0, 0.0)
	cm.spread = 70.0
	cm.initial_velocity_min = 4.0
	cm.initial_velocity_max = 8.0
	confetti_particles.process_material = cm
	var quad := BoxMesh.new()
	quad.size = Vector3(0.11, 0.11, 0.02)
	confetti_particles.draw_pass_1 = quad
	add_child(confetti_particles)

	rideon_particles = GPUParticles3D.new()
	rideon_particles.amount = 24
	rideon_particles.lifetime = 1.1
	rideon_particles.one_shot = true
	rideon_particles.emitting = false
	var rm := ParticleProcessMaterial.new()
	rm.direction = Vector3(0.0, 1.0, 0.0)
	rm.spread = 55.0
	rm.initial_velocity_min = 2.5
	rm.initial_velocity_max = 5.5
	rideon_particles.process_material = rm
	var rmesh := BoxMesh.new()
	rmesh.size = Vector3(0.09, 0.09, 0.09)
	rideon_particles.draw_pass_1 = rmesh
	add_child(rideon_particles)

	powerup_particles = GPUParticles3D.new()
	powerup_particles.amount = 32
	powerup_particles.lifetime = 0.50
	powerup_particles.emitting = false
	powerup_particles.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	var pum := ParticleProcessMaterial.new()
	pum.emission_shape = ParticleProcessMaterial.EMISSION_SHAPE_BOX
	pum.emission_box_extents = Vector3(0.55, 0.50, 0.45)
	pum.direction = Vector3(0.0, 0.15, -1.0)
	pum.spread = 14.0
	pum.initial_velocity_min = 4.5
	pum.initial_velocity_max = 8.5
	pum.gravity = Vector3.ZERO
	powerup_particles.process_material = pum
	var pmesh := BoxMesh.new()
	pmesh.size = Vector3(0.04, 0.04, 0.48)
	powerup_mat = StandardMaterial3D.new()
	powerup_mat.albedo_color = Color(0.24, 0.72, 1.0, 0.78)
	powerup_mat.emission_enabled = true
	powerup_mat.emission = Color(0.24, 0.72, 1.0)
	powerup_mat.emission_energy_multiplier = 2.0
	powerup_mat.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	powerup_mat.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	pmesh.material = powerup_mat
	powerup_particles.draw_pass_1 = pmesh
	add_child(powerup_particles)

	rain_particles = GPUParticles3D.new()
	rain_particles.amount = 1100
	rain_particles.lifetime = 0.65
	rain_particles.emitting = false
	var rain_m := ParticleProcessMaterial.new()
	rain_m.emission_shape = ParticleProcessMaterial.EMISSION_SHAPE_BOX
	rain_m.emission_box_extents = Vector3(11.0, 2.0, 11.0)
	rain_m.direction = Vector3(0.0, -1.0, -0.32)
	rain_m.initial_velocity_min = 14.0
	rain_m.initial_velocity_max = 18.0
	rain_particles.process_material = rain_m
	var drop := BoxMesh.new()
	drop.size = Vector3(0.0035, 0.36, 0.0035)
	var drop_mat := StandardMaterial3D.new()
	drop_mat.albedo_color = Color(0.80, 0.87, 0.95, 0.26)
	drop_mat.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	drop_mat.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	drop.material = drop_mat
	rain_particles.draw_pass_1 = drop
	add_child(rain_particles)

	gravel_particles = GPUParticles3D.new()
	gravel_particles.amount = 28
	gravel_particles.lifetime = 0.65
	gravel_particles.emitting = false
	gravel_particles.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	var gm := ParticleProcessMaterial.new()
	gm.direction = Vector3(0.0, 0.35, -1.0)
	gm.spread = 28.0
	gm.initial_velocity_min = 1.5
	gm.initial_velocity_max = 3.5
	gm.gravity = Vector3(0.0, -2.0, 0.0)
	gravel_particles.process_material = gm
	# Weiche Woelkchen, die aufgehen und verblassen — keine Kugeln
	gm.scale_min = 0.5
	gm.scale_max = 1.1
	var grow := Curve.new()
	grow.add_point(Vector2(0.0, 0.25))
	grow.add_point(Vector2(1.0, 1.0))
	var grow_tex := CurveTexture.new()
	grow_tex.curve = grow
	gm.scale_curve = grow_tex
	var fade := Gradient.new()
	fade.set_color(0, Color(1.0, 1.0, 1.0, 1.0))
	fade.set_color(1, Color(1.0, 1.0, 1.0, 0.0))
	var fade_tex := GradientTexture1D.new()
	fade_tex.gradient = fade
	gm.color_ramp = fade_tex
	var puff := Gradient.new()
	puff.set_color(0, Color(1.0, 1.0, 1.0, 1.0))
	puff.set_color(1, Color(1.0, 1.0, 1.0, 0.0))
	var puff_tex := GradientTexture2D.new()
	puff_tex.gradient = puff
	puff_tex.width = 32
	puff_tex.height = 32
	puff_tex.fill = GradientTexture2D.FILL_RADIAL
	puff_tex.fill_from = Vector2(0.5, 0.5)
	puff_tex.fill_to = Vector2(1.0, 0.5)
	var dust := QuadMesh.new()
	dust.size = Vector2(0.42, 0.42)
	gravel_mat = StandardMaterial3D.new()
	gravel_mat.albedo_color = Color(0.66, 0.58, 0.44, 0.48)
	gravel_mat.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	gravel_mat.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	gravel_mat.billboard_mode = BaseMaterial3D.BILLBOARD_PARTICLES
	gravel_mat.billboard_keep_scale = true
	gravel_mat.vertex_color_use_as_albedo = true
	gravel_mat.albedo_texture = puff_tex
	dust.material = gravel_mat
	gravel_particles.draw_pass_1 = dust
	add_child(gravel_particles)

	segment_confetti_particles = CPUParticles3D.new()
	segment_confetti_particles.name = "SegmentConfettiParticles"
	segment_confetti_particles.amount = 64
	segment_confetti_particles.lifetime = 1.85
	segment_confetti_particles.one_shot = true
	segment_confetti_particles.explosiveness = 0.92
	segment_confetti_particles.emitting = false
	segment_confetti_particles.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	segment_confetti_particles.emission_shape = CPUParticles3D.EMISSION_SHAPE_BOX
	segment_confetti_particles.emission_box_extents = Vector3(2.4, 0.22, 0.25)
	segment_confetti_particles.direction = Vector3(0.0, 1.0, 0.0)
	segment_confetti_particles.spread = 76.0
	segment_confetti_particles.gravity = Vector3(0.0, -5.6, 0.0)
	segment_confetti_particles.initial_velocity_min = 4.2
	segment_confetti_particles.initial_velocity_max = 9.2
	segment_confetti_particles.angular_velocity_min = -320.0
	segment_confetti_particles.angular_velocity_max = 320.0
	segment_confetti_particles.damping_min = 0.8
	segment_confetti_particles.damping_max = 1.6
	var conf_ramp := Gradient.new()
	conf_ramp.set_color(0, Color(1.0, 0.82, 0.14))
	conf_ramp.add_point(0.25, Color(0.10, 0.88, 0.98))
	conf_ramp.add_point(0.50, Color(0.98, 0.30, 0.22))
	conf_ramp.add_point(0.75, Color(0.18, 0.90, 0.52))
	conf_ramp.set_color(1, Color(0.96, 0.38, 0.86))
	segment_confetti_particles.color_initial_ramp = conf_ramp
	var conf_quad := QuadMesh.new()
	conf_quad.size = Vector2(0.14, 0.11)
	var conf_mat := StandardMaterial3D.new()
	conf_mat.vertex_color_use_as_albedo = true
	conf_mat.cull_mode = BaseMaterial3D.CULL_DISABLED
	conf_mat.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	conf_quad.material = conf_mat
	segment_confetti_particles.mesh = conf_quad
	add_child(segment_confetti_particles)

	snow_particles = CPUParticles3D.new()
	snow_particles.name = "SnowParticles"
	snow_particles.amount = 140
	snow_particles.lifetime = 3.2
	snow_particles.preprocess = 1.0
	snow_particles.emitting = false
	snow_particles.visible = false
	snow_particles.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	snow_particles.emission_shape = CPUParticles3D.EMISSION_SHAPE_BOX
	snow_particles.emission_box_extents = Vector3(13.0, 2.5, 13.0)
	snow_particles.direction = Vector3(0.0, -1.0, -0.15)
	snow_particles.spread = 22.0
	snow_particles.gravity = Vector3(0.18, -0.45, 0.08)
	snow_particles.initial_velocity_min = 1.4
	snow_particles.initial_velocity_max = 2.6
	snow_particles.tangential_accel_min = -0.6
	snow_particles.tangential_accel_max = 0.6
	snow_particles.scale_amount_min = 0.65
	snow_particles.scale_amount_max = 1.35
	var flake_bytes := PackedByteArray()
	flake_bytes.resize(16 * 16 * 4)
	for py in range(16):
		for px in range(16):
			var dx: float = (float(px) + 0.5 - 8.0) / 7.5
			var dy: float = (float(py) + 0.5 - 8.0) / 7.5
			var r2: float = dx * dx + dy * dy
			var alpha: float = clampf(1.0 - r2, 0.0, 1.0)
			var a_byte: int = clampi(int(roundf(alpha * alpha * 255.0)), 0, 255)
			var off: int = (py * 16 + px) * 4
			flake_bytes[off] = 255
			flake_bytes[off + 1] = 255
			flake_bytes[off + 2] = 255
			flake_bytes[off + 3] = a_byte
	var flake_img := Image.create_from_data(16, 16, false, Image.FORMAT_RGBA8, flake_bytes)
	var flake_tex := ImageTexture.create_from_image(flake_img)
	var flake_mat := StandardMaterial3D.new()
	flake_mat.albedo_color = Color(0.95, 0.97, 1.0, 0.86)
	flake_mat.albedo_texture = flake_tex
	flake_mat.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	flake_mat.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	flake_mat.billboard_mode = BaseMaterial3D.BILLBOARD_PARTICLES
	flake_mat.billboard_keep_scale = true
	var flake_quad := QuadMesh.new()
	flake_quad.size = Vector2(0.11, 0.11)
	flake_quad.material = flake_mat
	snow_particles.mesh = flake_quad
	add_child(snow_particles)

# ==============================================================================
# Garage Studio Mode (Turntable Showcase with 3-Point Studio Lighting)
# ==============================================================================

func _ensure_garage_studio_scene() -> void:
	if garage_studio_root != null and is_instance_valid(garage_studio_root):
		return
	garage_studio_root = Node3D.new()
	garage_studio_root.name = "GarageStudioRoot"
	garage_studio_root.visible = false
	add_child(garage_studio_root)

	garage_pedestal_mat = StandardMaterial3D.new()
	garage_pedestal_mat.roughness = 0.62
	garage_pedestal_mat.metallic = 0.14

	garage_rim_mat = StandardMaterial3D.new()
	garage_rim_mat.roughness = 0.36
	garage_rim_mat.metallic = 0.62

	garage_base_mat = StandardMaterial3D.new()
	garage_base_mat.roughness = 0.78
	garage_base_mat.metallic = 0.10

	# Top platter (surface flush at y = -0.001 so rider tires rest cleanly on y = 0.0)
	var platter := MeshInstance3D.new()
	var platter_mesh := CylinderMesh.new()
	platter_mesh.top_radius = 1.24
	platter_mesh.bottom_radius = 1.26
	platter_mesh.height = 0.044
	platter_mesh.radial_segments = 48
	platter.mesh = platter_mesh
	platter.material_override = garage_pedestal_mat
	platter.position = Vector3(0.0, -0.023, 0.0)
	platter.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	garage_studio_root.add_child(platter)

	# Precision metallic outer bezel ring
	var rim := MeshInstance3D.new()
	var rim_mesh := CylinderMesh.new()
	rim_mesh.top_radius = 1.28
	rim_mesh.bottom_radius = 1.30
	rim_mesh.height = 0.042
	rim_mesh.radial_segments = 48
	rim.mesh = rim_mesh
	rim.material_override = garage_rim_mat
	rim.position = Vector3(0.0, -0.024, 0.0)
	rim.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	garage_studio_root.add_child(rim)

	# Recessed lower plinth tier
	var base := MeshInstance3D.new()
	var base_mesh := CylinderMesh.new()
	base_mesh.top_radius = 1.08
	base_mesh.bottom_radius = 1.00
	base_mesh.height = 0.038
	base_mesh.radial_segments = 48
	base.mesh = base_mesh
	base.material_override = garage_base_mat
	base.position = Vector3(0.0, -0.062, 0.0)
	base.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	garage_studio_root.add_child(base)

	# Soft 3-point studio lighting: Key (with focused ortho shadow), cool Fill, crisp Rim
	garage_key_light = DirectionalLight3D.new()
	garage_key_light.rotation_degrees = Vector3(-42.0, -35.0, 0.0)
	garage_key_light.light_color = Color(1.0, 0.97, 0.93)
	garage_key_light.light_energy = 1.30
	garage_key_light.shadow_enabled = true
	garage_key_light.directional_shadow_mode = DirectionalLight3D.SHADOW_ORTHOGONAL
	garage_key_light.directional_shadow_max_distance = 8.0
	garage_key_light.shadow_bias = 0.015
	garage_key_light.shadow_normal_bias = 0.4
	garage_key_light.shadow_blur = 1.5
	garage_studio_root.add_child(garage_key_light)

	garage_fill_light = DirectionalLight3D.new()
	garage_fill_light.rotation_degrees = Vector3(-24.0, 128.0, 0.0)
	garage_fill_light.light_color = Color(0.84, 0.91, 1.0)
	garage_fill_light.light_energy = 0.50
	garage_fill_light.shadow_enabled = false
	garage_studio_root.add_child(garage_fill_light)

	garage_rim_light = DirectionalLight3D.new()
	garage_rim_light.rotation_degrees = Vector3(-28.0, 175.0, 0.0)
	garage_rim_light.light_color = Color(0.92, 0.96, 1.0)
	garage_rim_light.light_energy = 0.68
	garage_rim_light.shadow_enabled = false
	garage_studio_root.add_child(garage_rim_light)

func _apply_garage_studio_theme(dark: bool) -> void:
	if world_env != null and world_env.environment != null:
		var env := world_env.environment
		env.background_mode = Environment.BG_COLOR
		env.fog_enabled = false
		env.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR
		if dark:
			env.background_color = Color(0.067, 0.082, 0.114)
			env.ambient_light_color = Color(0.72, 0.78, 0.90)
			env.ambient_light_energy = 0.44
		else:
			env.background_color = Color(0.89, 0.87, 0.83)
			env.ambient_light_color = Color(0.92, 0.90, 0.87)
			env.ambient_light_energy = 0.56

	if garage_pedestal_mat != null:
		garage_pedestal_mat.albedo_color = Color(0.14, 0.17, 0.22) if dark else Color(0.80, 0.77, 0.72)
	if garage_rim_mat != null:
		garage_rim_mat.albedo_color = Color(0.32, 0.37, 0.46) if dark else Color(0.60, 0.57, 0.52)
	if garage_base_mat != null:
		garage_base_mat.albedo_color = Color(0.09, 0.11, 0.15) if dark else Color(0.68, 0.65, 0.60)
	if garage_key_light != null:
		garage_key_light.light_energy = 1.36 if dark else 1.24
	if garage_fill_light != null:
		garage_fill_light.light_energy = 0.46 if dark else 0.56
	if garage_rim_light != null:
		garage_rim_light.light_energy = 0.72 if dark else 0.44

func _enter_garage_mode() -> void:
	if garage_mode:
		_apply_garage_studio_theme(garage_dark_theme)
		return

	_ensure_garage_studio_scene()
	garage_saved_tron = tron_enabled
	garage_saved_state = {
		"sun_visible": sun_light.visible if sun_light != null else true,
		"player_visible": player_rig.visible if player_rig != null else true,
		"player_pos": player_rig.position if player_rig != null else Vector3.ZERO,
		"player_basis": player_rig.basis if player_rig != null else Basis.IDENTITY,
		"cam_fov": camera.fov if camera != null else 55.0,
		"cam_near": camera.near if camera != null else 0.15,
		"cam_far": camera.far if camera != null else 1800.0,
		"vp_scale": get_viewport().scaling_3d_scale if get_viewport() != null else 1.0,
	}
	if world_env != null and world_env.environment != null:
		var env := world_env.environment
		garage_saved_state["env_bg_mode"] = env.background_mode
		garage_saved_state["env_bg_color"] = env.background_color
		garage_saved_state["env_amb_src"] = env.ambient_light_source
		garage_saved_state["env_amb_col"] = env.ambient_light_color
		garage_saved_state["env_amb_energy"] = env.ambient_light_energy
		garage_saved_state["env_amb_sky"] = env.ambient_light_sky_contribution
		garage_saved_state["env_fog_enabled"] = env.fog_enabled
		garage_saved_state["env_fog_density"] = env.fog_density

	garage_mode = true
	garage_snapped = true
	garage_frames_rendered = 0
	garage_ready_notified = false
	garage_orbit_deg = garage_target_orbit_deg
	garage_offset_x = garage_target_offset_x
	garage_offset_y = garage_target_offset_y

	if get_viewport() != null:
		get_viewport().scaling_3d_scale = 1.0

	if world_root != null and is_instance_valid(world_root):
		world_root.visible = false
	if arch_root != null and is_instance_valid(arch_root):
		arch_root.visible = false
	if km_marker_root != null and is_instance_valid(km_marker_root):
		km_marker_root.visible = false
	if ghost_rig != null and is_instance_valid(ghost_rig):
		ghost_rig.visible = false
	if pacer_rig != null and is_instance_valid(pacer_rig):
		pacer_rig.visible = false
	if pack_root != null and is_instance_valid(pack_root):
		pack_root.visible = false
	if bird_root != null and is_instance_valid(bird_root):
		bird_root.visible = false
	if cockpit_root != null and is_instance_valid(cockpit_root):
		cockpit_root.visible = false
	if player_label != null and is_instance_valid(player_label):
		player_label.visible = false
	if sun_light != null and is_instance_valid(sun_light):
		sun_light.visible = false
	if streetlight_root != null and is_instance_valid(streetlight_root):
		streetlight_root.visible = false
	_hide_streetlight_pool()

	active_powerup_kind = "NONE"
	for p in [draft_particles, confetti_particles, rideon_particles, powerup_particles, rain_particles, gravel_particles]:
		if p != null and is_instance_valid(p):
			(p as GPUParticles3D).emitting = false
			(p as GPUParticles3D).visible = false
	if segment_confetti_particles != null and is_instance_valid(segment_confetti_particles):
		segment_confetti_particles.emitting = false
		segment_confetti_particles.visible = false
	if snow_particles != null and is_instance_valid(snow_particles):
		snow_particles.emitting = false
		snow_particles.visible = false
	for ln in bike_light_nodes:
		if ln != null and is_instance_valid(ln) and ln is Node3D:
			(ln as Node3D).visible = false

	if garage_studio_root != null and is_instance_valid(garage_studio_root):
		garage_studio_root.visible = true

	if player_rig != null and is_instance_valid(player_rig):
		player_rig.visible = true
		player_rig.position = Vector3.ZERO
		player_rig.basis = Basis.IDENTITY
	var mnode_raw: Variant = player_actor.get("model", null)
	if mnode_raw != null and is_instance_valid(mnode_raw) and mnode_raw is Node3D:
		var mnode: Node3D = mnode_raw as Node3D
		mnode.visible = true
		mnode.position = Vector3.ZERO
		mnode.rotation = Vector3.ZERO

	if garage_saved_tron:
		_apply_tron_visual(false)
	if not pending_avatar_payload.is_empty():
		_apply_avatar_appearance(player_actor, pending_avatar_payload)
	elif not pending_avatar_colors.is_empty():
		_apply_avatar_colors(player_actor, pending_avatar_colors)

	_apply_garage_studio_theme(garage_dark_theme)
	_update_garage_camera(0.0, true)

func _update_garage_mode(delta: float) -> void:
	if player_rig != null and is_instance_valid(player_rig):
		player_rig.position = Vector3.ZERO
		player_rig.basis = Basis.IDENTITY
	_animate_actor(player_actor, delta, 1.8, 26.0)
	_update_garage_camera(delta, garage_snapped)
	garage_snapped = false

	garage_frames_rendered += 1
	if garage_frames_rendered >= 2 and not garage_ready_notified:
		garage_ready_notified = true
		if bridge != null:
			bridge.call("notifyWorldReady")

func _update_garage_camera(delta: float, snap: bool) -> void:
	if camera == null or not is_instance_valid(camera):
		return
	if snap:
		garage_orbit_deg = garage_target_orbit_deg
		garage_offset_x = garage_target_offset_x
		garage_offset_y = garage_target_offset_y
	else:
		var smooth: float = clampf(1.0 - exp(-delta / 0.07), 0.0, 1.0)
		var diff: float = wrapf(garage_target_orbit_deg - garage_orbit_deg, -180.0, 180.0)
		garage_orbit_deg += diff * smooth
		garage_offset_x += (garage_target_offset_x - garage_offset_x) * smooth
		garage_offset_y += (garage_target_offset_y - garage_offset_y) * smooth

	var aspect: float = 1.0
	if get_viewport() != null:
		var vp_size: Vector2 = get_viewport().get_visible_rect().size
		if vp_size.x > 0.0 and vp_size.y > 0.0:
			aspect = clampf(vp_size.x / vp_size.y, 0.35, 2.5)

	var fov_deg: float = 42.0
	var half_tan_v: float = tan(deg_to_rad(fov_deg * 0.5))
	var pane_frac_x: float = clampf(1.0 - absf(garage_offset_x) * 1.6, 0.44, 1.0)
	var pane_frac_y: float = clampf(1.0 - absf(garage_offset_y) * 2.4, 0.34, 1.0)
	var inline_margin: float = 1.48 if (absf(garage_offset_x) > 0.05 or absf(garage_offset_y) > 0.05) else 1.28
	var dist_v: float = (1.85 * 0.5) / (half_tan_v * pane_frac_y) * inline_margin
	var dist_h: float = (2.30 * 0.5) / (half_tan_v * aspect * pane_frac_x) * 1.12
	var dist: float = clampf(maxf(dist_v, dist_h), 3.0, 9.2)

	var yaw_rad: float = deg_to_rad(garage_orbit_deg)
	var pitch_rad: float = deg_to_rad(14.0)
	var horiz: float = dist * cos(pitch_rad)
	var base_target: Vector3 = Vector3(0.0, 0.82, 0.02)
	var offset_vec: Vector3 = Vector3(-horiz * cos(yaw_rad), dist * sin(pitch_rad), horiz * sin(yaw_rad))
	var cam_forward: Vector3 = (-offset_vec).normalized()
	var cam_right: Vector3 = cam_forward.cross(Vector3.UP).normalized()
	if cam_right.length_squared() < 0.0001:
		cam_right = Vector3.RIGHT
	var cam_target: Vector3 = base_target - (cam_right * garage_offset_x * dist * 0.95) - (Vector3.UP * garage_offset_y * dist * 0.65)
	var eye: Vector3 = cam_target + offset_vec

	camera.fov = fov_deg
	camera.near = 0.1
	camera.far = 60.0
	camera.position = eye
	camera.look_at(cam_target, Vector3.UP)

func _exit_garage_mode() -> void:
	if not garage_mode:
		return
	garage_mode = false
	garage_frames_rendered = 0
	garage_ready_notified = false
	garage_offset_x = 0.0
	garage_target_offset_x = 0.0
	garage_offset_y = 0.0
	garage_target_offset_y = 0.0

	if garage_studio_root != null and is_instance_valid(garage_studio_root):
		garage_studio_root.visible = false

	if world_root != null and is_instance_valid(world_root):
		world_root.visible = true
	if arch_root != null and is_instance_valid(arch_root):
		arch_root.visible = true
	if km_marker_root != null and is_instance_valid(km_marker_root):
		km_marker_root.visible = true
	if pack_root != null and is_instance_valid(pack_root):
		pack_root.visible = true
	if bird_root != null and is_instance_valid(bird_root):
		bird_root.visible = graphics_particles_enabled
	if streetlight_root != null and is_instance_valid(streetlight_root):
		streetlight_root.visible = true

	active_powerup_kind = "NONE"
	for p in [draft_particles, confetti_particles, rideon_particles, powerup_particles, rain_particles, gravel_particles]:
		if p != null and is_instance_valid(p):
			(p as GPUParticles3D).emitting = false
			(p as GPUParticles3D).visible = true
	if segment_confetti_particles != null and is_instance_valid(segment_confetti_particles):
		segment_confetti_particles.emitting = false
		segment_confetti_particles.visible = true
	_sync_snow_particles()

	if sun_light != null and is_instance_valid(sun_light):
		sun_light.visible = bool(garage_saved_state.get("sun_visible", true))
	if camera != null and is_instance_valid(camera):
		camera.fov = float(garage_saved_state.get("cam_fov", 55.0))
		camera.near = float(garage_saved_state.get("cam_near", 0.15))
		var saved_far := float(garage_saved_state.get("cam_far", 1800.0))
		camera.far = saved_far if saved_far >= 100.0 else 1800.0
	if get_viewport() != null:
		get_viewport().scaling_3d_scale = clampf(float(garage_saved_state.get("vp_scale", 1.0)), 0.65, 1.0)
	if world_env != null and is_instance_valid(world_env) and world_env.environment != null:
		var env := world_env.environment
		env.background_mode = int(garage_saved_state.get("env_bg_mode", Environment.BG_SKY))
		var saved_bg_col: Variant = garage_saved_state.get("env_bg_color", null)
		if saved_bg_col is Color:
			env.background_color = saved_bg_col as Color
		env.ambient_light_source = int(garage_saved_state.get("env_amb_src", Environment.AMBIENT_SOURCE_SKY))
		var saved_amb_col: Variant = garage_saved_state.get("env_amb_col", null)
		if saved_amb_col is Color:
			env.ambient_light_color = saved_amb_col as Color
		env.ambient_light_energy = float(garage_saved_state.get("env_amb_energy", 0.48))
		env.ambient_light_sky_contribution = float(garage_saved_state.get("env_amb_sky", 0.78))
		env.fog_enabled = bool(garage_saved_state.get("env_fog_enabled", true))
		env.fog_density = float(garage_saved_state.get("env_fog_density", 0.00014))
	if player_rig != null and is_instance_valid(player_rig):
		player_rig.visible = bool(garage_saved_state.get("player_visible", true))
		var saved_pos: Variant = garage_saved_state.get("player_pos", Vector3.ZERO)
		player_rig.position = (saved_pos as Vector3) if (saved_pos is Vector3) else Vector3.ZERO
		var saved_basis: Variant = garage_saved_state.get("player_basis", Basis.IDENTITY)
		player_rig.basis = (saved_basis as Basis).orthonormalized() if (saved_basis is Basis) else Basis.IDENTITY
	var mnode_raw: Variant = player_actor.get("model", null)
	if mnode_raw != null and is_instance_valid(mnode_raw) and mnode_raw is Node3D:
		var mnode: Node3D = mnode_raw as Node3D
		mnode.visible = (camera_mode != "HANDLEBAR")
		mnode.position = Vector3.ZERO
		mnode.rotation = Vector3.ZERO

	garage_saved_state.clear()
	tron_enabled = garage_saved_tron
	if tron_enabled:
		_apply_tron_visual(true)
	_apply_atmosphere()
	cam_snapped = true
	print("TrailscapeGodot: garage->world cleanup ok")

# ==============================================================================
# Village Night Streetlights (Emissive Lamp Heads + Pooled OmniLight3D)
# ==============================================================================

func _setup_streetlights() -> void:
	streetlight_root = Node3D.new()
	streetlight_root.name = "VillageStreetlights"
	add_child(streetlight_root)

	streetlight_head_mat = StandardMaterial3D.new()
	streetlight_head_mat.albedo_color = Color(0.32, 0.32, 0.30)
	streetlight_head_mat.roughness = 0.35
	streetlight_head_mat.emission_enabled = true
	streetlight_head_mat.emission = Color(1.0, 0.74, 0.34)
	streetlight_head_mat.emission_energy_multiplier = 0.0

	streetlight_head_mesh = SphereMesh.new()
	streetlight_head_mesh.radius = 0.21
	streetlight_head_mesh.height = 0.11
	streetlight_head_mesh.radial_segments = 8
	streetlight_head_mesh.rings = 4
	streetlight_head_mesh.material = streetlight_head_mat

	streetlight_pole_mat = StandardMaterial3D.new()
	streetlight_pole_mat.albedo_color = Color(0.28, 0.29, 0.31)
	streetlight_pole_mat.roughness = 0.65
	streetlight_pole_mat.metallic = 0.35

	streetlight_pole_mesh = CylinderMesh.new()
	streetlight_pole_mesh.top_radius = 0.045
	streetlight_pole_mesh.bottom_radius = 0.075
	streetlight_pole_mesh.height = 6.1
	streetlight_pole_mesh.radial_segments = 6
	streetlight_pole_mesh.material = streetlight_pole_mat

	streetlight_pool.clear()
	for i in range(STREETLIGHT_POOL_SIZE):
		var light := OmniLight3D.new()
		light.name = "StreetlightPool_%d" % i
		light.light_color = Color(1.0, 0.74, 0.36)
		light.light_energy = 0.0
		light.omni_range = STREETLIGHT_OMNI_RANGE
		light.omni_attenuation = 1.45
		light.shadow_enabled = false
		light.visible = false
		streetlight_root.add_child(light)
		streetlight_pool.append(light)

func _sync_streetlight_atmosphere() -> void:
	var night_w := clampf(current_building_night, 0.0, 1.0)
	if streetlight_head_mat != null and is_instance_valid(streetlight_head_mat):
		if night_w <= 0.01:
			streetlight_head_mat.albedo_color = Color(0.32, 0.32, 0.30)
			streetlight_head_mat.emission_energy_multiplier = 0.0
		else:
			streetlight_head_mat.albedo_color = Color(0.32, 0.32, 0.30).lerp(Color(1.0, 0.85, 0.56), night_w)
			streetlight_head_mat.emission = Color(1.0, 0.70, 0.28).lerp(Color(1.0, 0.76, 0.38), night_w)
			streetlight_head_mat.emission_energy_multiplier = lerpf(0.0, 3.6, night_w)
	if has_rider_scene_pos:
		_update_streetlights(last_rider_scene_pos)

func _sync_streetlight_quality(tier: int) -> void:
	var want_lights := (tier >= 1)
	if want_lights == streetlight_lights_enabled:
		return
	streetlight_lights_enabled = want_lights
	if not streetlight_lights_enabled:
		_hide_streetlight_pool()
	elif has_rider_scene_pos:
		_update_streetlights(last_rider_scene_pos)

func _hide_streetlight_pool() -> void:
	for item in streetlight_pool:
		if item != null and is_instance_valid(item) and item is OmniLight3D:
			var light: OmniLight3D = item as OmniLight3D
			light.visible = false
			light.light_energy = 0.0
	streetlight_pool_active = false

func _clear_streetlights() -> void:
	streetlight_tile_lamps.clear()
	streetlight_all_lamps = PackedVector3Array()
	streetlight_dirty = false
	has_rider_scene_pos = false
	_hide_streetlight_pool()

func _rebuild_streetlight_cache() -> void:
	var packed := PackedVector3Array()
	for tid in streetlight_tile_lamps.keys():
		var arr: Variant = streetlight_tile_lamps[tid]
		if typeof(arr) == TYPE_ARRAY:
			for pos_raw in (arr as Array):
				if pos_raw is Vector3:
					packed.append(pos_raw as Vector3)
	streetlight_all_lamps = packed
	streetlight_dirty = false

func _update_streetlights(p_pos: Vector3) -> void:
	if streetlight_dirty:
		_rebuild_streetlight_cache()

	var night_w := clampf(current_building_night, 0.0, 1.0)
	if not streetlight_lights_enabled or night_w <= 0.01 or streetlight_all_lamps.is_empty():
		if streetlight_pool_active:
			_hide_streetlight_pool()
		return

	var rider_world_pos := p_pos + floating_origin
	var max_dist_sq := STREETLIGHT_MAX_DIST_M * STREETLIGHT_MAX_DIST_M
	var best_pos: Array[Vector3] = []
	var best_dist_sq: Array[float] = []

	for i in range(streetlight_all_lamps.size()):
		var lp: Vector3 = streetlight_all_lamps[i]
		var dx := lp.x - rider_world_pos.x
		var dz := lp.z - rider_world_pos.z
		var d2 := dx * dx + dz * dz
		if d2 > max_dist_sq:
			continue
		var inserted := false
		for j in range(best_dist_sq.size()):
			if d2 < best_dist_sq[j]:
				best_dist_sq.insert(j, d2)
				best_pos.insert(j, lp)
				inserted = true
				break
		if not inserted and best_dist_sq.size() < STREETLIGHT_POOL_SIZE:
			best_dist_sq.append(d2)
			best_pos.append(lp)
		if best_dist_sq.size() > STREETLIGHT_POOL_SIZE:
			best_dist_sq.resize(STREETLIGHT_POOL_SIZE)
			best_pos.resize(STREETLIGHT_POOL_SIZE)

	var found := best_pos.size()
	for i in range(streetlight_pool.size()):
		var light_raw: Variant = streetlight_pool[i]
		if light_raw == null or not is_instance_valid(light_raw) or not (light_raw is OmniLight3D):
			continue
		var light: OmniLight3D = light_raw as OmniLight3D
		if i < found:
			var dist := sqrt(best_dist_sq[i])
			var dist_fade := clampf(
				1.0 - (dist - STREETLIGHT_FADE_START_M) / maxf(STREETLIGHT_MAX_DIST_M - STREETLIGHT_FADE_START_M, 1.0),
				0.0,
				1.0,
			)
			var energy := STREETLIGHT_PEAK_ENERGY * night_w * dist_fade
			light.position = best_pos[i] - floating_origin
			light.light_energy = energy
			light.visible = energy > 0.02
		else:
			light.visible = false
			light.light_energy = 0.0
	streetlight_pool_active = (found > 0)

func _register_tile_streetlights(tile_root: Node3D, tile_meta: Dictionary, tid: String) -> void:
	if tile_root == null or not is_instance_valid(tile_root):
		return
	var anchor := _tile_anchor_enu(tile_meta)
	var local_heads: Array[Vector3] = []
	var tile_lamps: Array[Vector3] = []
	var pole_xforms: Array[Transform3D] = []

	_scan_tile_lamp_nodes(tile_root, tile_root, anchor, local_heads, tile_lamps, 0)
	_detect_props_lamps(tile_root, anchor, local_heads, tile_lamps)
	if tile_lamps.is_empty():
		_collect_fallback_village_lamps(tile_root, anchor, local_heads, tile_lamps, pole_xforms)

	if not local_heads.is_empty() and streetlight_head_mesh != null:
		var head_xforms: Array[Transform3D] = []
		head_xforms.resize(local_heads.size())
		for i in range(local_heads.size()):
			head_xforms[i] = Transform3D(Basis.IDENTITY, local_heads[i])
		_spawn_tile_multimesh(tile_root, "village_streetlight_heads", streetlight_head_mesh, head_xforms)

	if not pole_xforms.is_empty() and streetlight_pole_mesh != null:
		_spawn_tile_multimesh(tile_root, "village_streetlight_poles", streetlight_pole_mesh, pole_xforms)

	if not tile_lamps.is_empty():
		streetlight_tile_lamps[tid] = tile_lamps
		streetlight_dirty = true

func _spawn_tile_multimesh(parent: Node3D, node_name: String, mesh: Mesh, xforms: Array[Transform3D]) -> void:
	if xforms.is_empty():
		return
	var mm := MultiMesh.new()
	mm.transform_format = MultiMesh.TRANSFORM_3D
	mm.mesh = mesh
	mm.instance_count = xforms.size()
	for i in range(xforms.size()):
		mm.set_instance_transform(i, xforms[i])
	var mmi := MultiMeshInstance3D.new()
	mmi.name = node_name
	mmi.multimesh = mm
	mmi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	parent.add_child(mmi)

func _is_lamp_node_name(nlow: String) -> bool:
	if "clamp" in nlow:
		return false
	return (
		"street_lamp" in nlow
		or "streetlight" in nlow
		or "lantern" in nlow
		or nlow.begins_with("lamp")
		or "_lamp" in nlow
	)

func _has_nearby_lamp(existing: Array[Vector3], cand: Vector3, xz_tol: float, y_tol: float) -> bool:
	for p in existing:
		if absf(p.x - cand.x) < xz_tol and absf(p.z - cand.z) < xz_tol and absf(p.y - cand.y) < y_tol:
			return true
	return false

func _scan_tile_lamp_nodes(
	node: Node,
	tile_root: Node3D,
	anchor: Vector3,
	local_heads: Array[Vector3],
	tile_lamps: Array[Vector3],
	depth: int = 0,
) -> void:
	if node == null or not is_instance_valid(node) or depth > 24:
		return
	if tile_root == null or not is_instance_valid(tile_root):
		return
	var tile_origin := Vector3(anchor.x, anchor.z, -anchor.y)
	if node != tile_root and node is Node3D:
		var nlow := node.name.to_lower()
		if _is_lamp_node_name(nlow):
			var xf := _relative_transform_to(node as Node3D, tile_root)
			var local_pos := xf.origin
			if node is MeshInstance3D and (node as MeshInstance3D).mesh != null:
				var aabb := (node as MeshInstance3D).mesh.get_aabb()
				var top_y := aabb.position.y + aabb.size.y
				var head_local := xf * Vector3(aabb.get_center().x, top_y - 0.12 if aabb.size.y > 1.5 else aabb.get_center().y, aabb.get_center().z)
				local_pos = head_local
			if not _has_nearby_lamp(local_heads, local_pos, 1.2, 0.8):
				local_heads.append(local_pos)
				tile_lamps.append(tile_origin + local_pos + Vector3(0.0, -0.20, 0.0))
	for c in node.get_children():
		_scan_tile_lamp_nodes(c, tile_root, anchor, local_heads, tile_lamps, depth + 1)

func _detect_props_lamps(
	tile_root: Node3D,
	anchor: Vector3,
	local_heads: Array[Vector3],
	tile_lamps: Array[Vector3],
) -> void:
	if tile_root == null or not is_instance_valid(tile_root):
		return
	var tile_origin := Vector3(anchor.x, anchor.z, -anchor.y)
	var props_meshes: Array = []
	_collect_tile_props_meshes(tile_root, props_meshes, 0)
	for item in props_meshes:
		if item == null or not is_instance_valid(item) or not (item is MeshInstance3D):
			continue
		var mi: MeshInstance3D = item as MeshInstance3D
		var mesh := mi.mesh
		if mesh == null:
			continue
		var rel_xf := _relative_transform_to(mi, tile_root)
		var has_xf := rel_xf != Transform3D.IDENTITY

		for s in range(mesh.get_surface_count()):
			if mesh.surface_get_primitive_type(s) != Mesh.PRIMITIVE_TRIANGLES:
				continue
			var arrays := mesh.surface_get_arrays(s)
			if arrays.is_empty() or arrays.size() <= Mesh.ARRAY_VERTEX:
				continue
			var raw_verts: Variant = arrays[Mesh.ARRAY_VERTEX]
			if not (raw_verts is PackedVector3Array):
				continue
			var verts: PackedVector3Array = raw_verts
			if verts.is_empty():
				continue
			var raw_nrms: Variant = arrays[Mesh.ARRAY_NORMAL] if arrays.size() > Mesh.ARRAY_NORMAL else null
			var nrms: PackedVector3Array = raw_nrms if (raw_nrms is PackedVector3Array) else PackedVector3Array()
			var has_nrms := nrms.size() == verts.size()
			var raw_cols: Variant = arrays[Mesh.ARRAY_COLOR] if arrays.size() > Mesh.ARRAY_COLOR else null
			var cols: PackedColorArray = raw_cols if (raw_cols is PackedColorArray) else PackedColorArray()
			var has_cols := cols.size() == verts.size()
			var raw_idx: Variant = arrays[Mesh.ARRAY_INDEX] if arrays.size() > Mesh.ARRAY_INDEX else null
			var has_idx := (raw_idx is PackedInt32Array) and (raw_idx as PackedInt32Array).size() >= 3
			var indices: PackedInt32Array = raw_idx if has_idx else PackedInt32Array()
			var tri_total := indices.size() if has_idx else verts.size()

			var k := 0
			while k + 2 < tri_total:
				var i0 := indices[k] if has_idx else k
				var i1 := indices[k + 1] if has_idx else (k + 1)
				var i2 := indices[k + 2] if has_idx else (k + 2)
				k += 3
				if i0 < 0 or i1 < 0 or i2 < 0 or i0 >= verts.size() or i1 >= verts.size() or i2 >= verts.size():
					continue

				if has_cols:
					var c0 := cols[i0]
					if c0.r < 0.65 or c0.g < 0.65 or c0.b < 0.55 or c0.b > c0.r + 0.08:
						continue

				var v0 := (rel_xf * verts[i0]) if has_xf else verts[i0]
				var v1 := (rel_xf * verts[i1]) if has_xf else verts[i1]
				var v2 := (rel_xf * verts[i2]) if has_xf else verts[i2]

				var dy_span := maxf(v0.y, maxf(v1.y, v2.y)) - minf(v0.y, minf(v1.y, v2.y))
				if dy_span > 0.08:
					continue
				var dx_span := maxf(v0.x, maxf(v1.x, v2.x)) - minf(v0.x, minf(v1.x, v2.x))
				var dz_span := maxf(v0.z, maxf(v1.z, v2.z)) - minf(v0.z, minf(v1.z, v2.z))
				if dx_span > 0.85 or dz_span > 0.85:
					continue

				if has_nrms:
					var n0 := (rel_xf.basis * nrms[i0]).normalized() if has_xf else nrms[i0]
					if n0.y > -0.85:
						continue
				else:
					var tri_n := (v1 - v0).cross(v2 - v0)
					if tri_n.length_squared() < 1e-8 or tri_n.normalized().y > -0.85:
						continue

				var center := (v0 + v1 + v2) / 3.0
				var world_e := anchor.x + center.x
				var world_n := anchor.y - center.z
				var world_u := anchor.z + center.y
				var track_hit := _nearest_track_height(world_e, world_n)
				if not bool(track_hit["ok"]):
					continue
				var height_above_track := world_u - float(track_hit["u"])
				if height_above_track < 2.5 or height_above_track > 9.5:
					continue

				var head_local := center + Vector3(0.0, -0.04, 0.0)
				if _has_nearby_lamp(local_heads, head_local, 1.2, 0.6):
					continue
				local_heads.append(head_local)
				tile_lamps.append(tile_origin + center + Vector3(0.0, -0.20, 0.0))

func _collect_tile_props_meshes(node: Node, out: Array, depth: int = 0) -> void:
	if node == null or not is_instance_valid(node) or depth > 24:
		return
	if node is MeshInstance3D:
		var mi := node as MeshInstance3D
		var p := mi.get_parent()
		if "props" in mi.name.to_lower() or (p != null and is_instance_valid(p) and "props" in p.name.to_lower()):
			out.append(mi)
	for c in node.get_children():
		_collect_tile_props_meshes(c, out, depth + 1)

func _collect_fallback_village_lamps(
	tile_root: Node3D,
	anchor: Vector3,
	local_heads: Array[Vector3],
	tile_lamps: Array[Vector3],
	pole_xforms: Array[Transform3D],
) -> void:
	if track_seg_grid.is_empty() or track_length_m < 20.0:
		return
	var building_cells := _collect_tile_building_cells(tile_root)
	var min_e := anchor.x - VEG_TILE_HALF_M
	var max_e := anchor.x + VEG_TILE_HALF_M
	var min_n := anchor.y - VEG_TILE_HALF_M
	var max_n := anchor.y + VEG_TILE_HALF_M
	var cx0 := floori((min_e - 8.0) / 16.0)
	var cx1 := floori((max_e + 8.0) / 16.0)
	var cz0 := floori((min_n - 8.0) / 16.0)
	var cz1 := floori((max_n + 8.0) / 16.0)
	var seg_set: Dictionary = {}
	for cx in range(cx0, cx1 + 1):
		for cz in range(cz0, cz1 + 1):
			var key := Vector2i(cx, cz)
			if track_seg_grid.has(key):
				for idx_raw in (track_seg_grid[key] as Array):
					seg_set[int(idx_raw)] = true
	if seg_set.is_empty():
		return

	var seg_ids := seg_set.keys()
	seg_ids.sort()
	var tile_origin := Vector3(anchor.x, anchor.z, -anchor.y)
	var seen_k: Dictionary = {}
	var placed := 0
	for s_raw in seg_ids:
		if placed >= 14:
			break
		var seg_i := int(s_raw)
		var d0 := float(seg_i) * track_step_m
		var d1 := minf(float(seg_i + 1) * track_step_m, track_length_m)
		var k_start := maxi(0, int(ceilf((d0 - 11.0) / 36.0)))
		var k_end := int(floorf((d1 - 11.0) / 36.0))
		for k in range(k_start, k_end + 1):
			if placed >= 14:
				break
			if seen_k.has(k):
				continue
			seen_k[k] = true
			var d := float(k) * 36.0 + 11.0
			if d < 10.0 or d > track_length_m - 10.0 or _is_near_arch(d):
				continue
			var surf := _surface_info_at(d)
			if bool(surf["is_bridge"]):
				continue
			var is_urban := bool(surf["is_urban"])
			var hw := float(surf["half_width"])
			var pose := _pose_at(d)
			var pos: Vector3 = pose["pos"]
			var heading_deg := float(pose["heading"])
			var side_sign := 1.0 if k % 2 == 0 else -1.0
			var right_e := cos(deg_to_rad(heading_deg))
			var right_n := -sin(deg_to_rad(heading_deg))
			var pole_off := hw + 1.35
			var head_off := hw + 0.30
			var pole_e := pos.x + right_e * (side_sign * pole_off)
			var pole_n := -pos.z + right_n * (side_sign * pole_off)
			if pole_e < min_e + 2.0 or pole_e >= max_e - 2.0 or pole_n < min_n + 2.0 or pole_n >= max_n - 2.0:
				continue
			if _is_near_other_track(pole_e, pole_n, d, 1.0):
				continue
			var pole_lx := pole_e - anchor.x
			var pole_lz := anchor.y - pole_n
			if not is_urban and not _has_nearby_building_cell(building_cells, pole_lx, pole_lz):
				continue
			var pole_cell := Vector2i(floori(pole_lx / 8.0), floori(pole_lz / 8.0))
			if building_cells.has(pole_cell):
				continue

			var road_ly := pos.y - anchor.z
			var head_e := pos.x + right_e * (side_sign * head_off)
			var head_n := -pos.z + right_n * (side_sign * head_off)
			var head_lx := head_e - anchor.x
			var head_lz := anchor.y - head_n
			var head_local := Vector3(head_lx, road_ly + 5.55, head_lz)
			if _has_nearby_lamp(local_heads, head_local, 1.5, 1.5):
				continue

			pole_xforms.append(Transform3D(Basis.IDENTITY, Vector3(pole_lx, road_ly + 2.55, pole_lz)))
			local_heads.append(head_local)
			tile_lamps.append(tile_origin + Vector3(head_lx, road_ly + 5.35, head_lz))
			placed += 1

func _collect_tile_building_cells(tile_root: Node3D) -> Dictionary:
	var cells: Dictionary = {}
	if tile_root == null or not is_instance_valid(tile_root):
		return cells
	var b_meshes: Array = []
	_collect_tile_building_meshes(tile_root, b_meshes, 0)
	for item in b_meshes:
		if item == null or not is_instance_valid(item) or not (item is MeshInstance3D):
			continue
		var mi: MeshInstance3D = item as MeshInstance3D
		var mesh := mi.mesh
		if mesh == null:
			continue
		var rel_xf := _relative_transform_to(mi, tile_root)
		var has_xf := rel_xf != Transform3D.IDENTITY
		for s in range(mesh.get_surface_count()):
			var arrays := mesh.surface_get_arrays(s)
			if arrays.is_empty() or arrays.size() <= Mesh.ARRAY_VERTEX:
				continue
			var raw_verts: Variant = arrays[Mesh.ARRAY_VERTEX]
			if not (raw_verts is PackedVector3Array):
				continue
			var verts: PackedVector3Array = raw_verts
			for vtx in verts:
				var p := (rel_xf * vtx) if has_xf else vtx
				var key := Vector2i(floori(p.x / 8.0), floori(p.z / 8.0))
				cells[key] = true
	return cells

func _collect_tile_building_meshes(node: Node, out: Array, depth: int = 0) -> void:
	if node == null or not is_instance_valid(node) or depth > 24:
		return
	if node is MeshInstance3D:
		var mi := node as MeshInstance3D
		var p := mi.get_parent()
		if "building" in mi.name.to_lower() or (p != null and is_instance_valid(p) and "building" in p.name.to_lower()):
			out.append(mi)
	for c in node.get_children():
		_collect_tile_building_meshes(c, out, depth + 1)

func _has_nearby_building_cell(cells: Dictionary, lx: float, lz: float) -> bool:
	if cells.is_empty():
		return false
	var cx := floori(lx / 8.0)
	var cz := floori(lz / 8.0)
	for ox in range(cx - 4, cx + 5):
		for oz in range(cz - 4, cz + 5):
			if cells.has(Vector2i(ox, oz)):
				return true
	return false

func _nearest_track_height(e: float, n: float) -> Dictionary:
	if track_seg_grid.is_empty():
		return {"ok": false, "u": 0.0}
	var cx := floori(e / 16.0)
	var cz := floori(n / 16.0)
	var best_d2 := 1e12
	var best_u := 0.0
	for ox in range(cx - 2, cx + 3):
		for oz in range(cz - 2, cz + 3):
			var key := Vector2i(ox, oz)
			if not track_seg_grid.has(key):
				continue
			for s_raw in (track_seg_grid[key] as Array):
				var s_idx := int(s_raw)
				if s_idx < 0 or s_idx + 1 >= track_e.size() or s_idx + 1 >= track_n.size() or s_idx + 1 >= track_u.size():
					continue
				var ax := track_e[s_idx]
				var az := track_n[s_idx]
				var bx := track_e[s_idx + 1]
				var bz := track_n[s_idx + 1]
				var dx := bx - ax
				var dz := bz - az
				var l2 := dx * dx + dz * dz
				var t := clampf(((e - ax) * dx + (n - az) * dz) / l2, 0.0, 1.0) if l2 > 1e-8 else 0.0
				var qx := ax + dx * t - e
				var qz := az + dz * t - n
				var d2 := qx * qx + qz * qz
				if d2 < best_d2:
					best_d2 = d2
					best_u = lerpf(track_u[s_idx], track_u[s_idx + 1], t)
	return {"ok": best_d2 <= 42.0 * 42.0, "u": best_u}

func _update_stats() -> void:
	var now := Time.get_ticks_msec()
	if now - last_stats_ms >= 1000:
		var fps := float(frame_count) * 1000.0 / maxf(float(now - last_stats_ms), 1.0)
		frame_count = 0
		last_stats_ms = now
		if bridge != null:
			bridge.call("notifyStats", fps, loaded_tiles.size())
