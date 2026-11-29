extends Node3D
## Trailscape Godot 4 Indoor World Controller
## High-detail 3D cycling world:
## - Loads real glTF 2.0 cyclist + road bike models (rider.glb, rider_lod.glb, ghost.glb)
##   with Garage zone coloring and synchronized pedal + wheel-spin animations.
## - Streams real-world glTF 2.0 (.glb) tiles with anisotropic filtering, surface normal detail,
##   reflective water, backlit alpha-scissored foliage, and instanced 3D trees from trees.glb.
## - Renders dynamic sky/sun/fog/shadows, Zwift-style chase camera, Route Arches,
##   RoboPacer Holo-Beacon + 3-rider peloton, and GPU weather/draft/celebration particles.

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
var anim_time: float = 0.0

var player_actor: Dictionary = {}
var ghost_actor: Dictionary = {}
var pacer_actor: Dictionary = {}
var pack_actors: Array = []
var pending_avatar_colors: Dictionary = {}

var player_label: Label3D = null
var pacer_label: Label3D = null
var ghost_label: Label3D = null
var pacer_beacon: Node3D = null

var draft_particles: GPUParticles3D = null
var confetti_particles: GPUParticles3D = null
var rideon_particles: GPUParticles3D = null
var rain_particles: GPUParticles3D = null
var gravel_particles: GPUParticles3D = null
var headlight: SpotLight3D = null
var taillight: OmniLight3D = null

var tron_enabled: bool = false
var rain_enabled: bool = false
var gravel_enabled: bool = false
var last_stats_ms: int = 0
var frame_count: int = 0

var detail_textures: Dictionary = {} # key -> ImageTexture
var tree_meshes: Dictionary = {} # "beech_0" -> Mesh

func _ready() -> void:
	if Engine.has_singleton("TrailscapeBridge"):
		bridge = Engine.get_singleton("TrailscapeBridge")

	_load_surface_detail_textures()
	_load_tree_library()

	# Load real 3D cyclist & bike models
	player_actor = _setup_rider_actor(player_rig, "res://indoor/models/rider.glb", false, {})
	_setup_bike_lights(player_rig)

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
	pacer_beacon = _build_holo_beacon(Color(0.96, 0.62, 0.04))
	pacer_rig.add_child(pacer_beacon)

	player_label = _make_label3d("You", Color(1.0, 1.0, 1.0), 2.02)
	player_rig.add_child(player_label)
	pacer_label = _make_label3d("RoboPacer", Color(1.0, 0.84, 0.25), 2.22)
	pacer_rig.add_child(pacer_label)
	ghost_label = _make_label3d("Ghost", Color(0.55, 0.90, 1.0), 2.02)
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
	]
	for i in range(3):
		var rig := Node3D.new()
		rig.visible = false
		pack_root.add_child(rig)
		var actor := _setup_rider_actor(rig, "res://indoor/models/rider_lod.glb", false, pack_kits[i])
		pack_actors.append(actor)

	if not pending_avatar_colors.is_empty():
		_apply_avatar_colors(player_actor, pending_avatar_colors)

	_setup_particles()
	_apply_sky(15.5, 0.25)
	print("TrailscapeGodot: _ready complete, riderGlb=", player_actor.get("is_glb", false), " treeTemplates=", tree_meshes.size(), " detailTex=", detail_textures.size())
	if bridge != null:
		bridge.call("notifyEngineReady", RenderingServer.get_video_adapter_name())

func _process(delta: float) -> void:
	anim_time += delta
	frame_count += 1
	_poll_commands()
	_poll_state(delta)
	_update_stats()

func _poll_commands() -> void:
	if bridge == null:
		return
	for _i in range(12):
		var raw: String = str(bridge.call("pollCommandJson"))
		if raw.is_empty():
			return
		var parsed = JSON.parse_string(raw)
		if typeof(parsed) != TYPE_DICTIONARY:
			continue
		var kind: String = str(parsed.get("type", ""))
		print("TrailscapeGodot: cmd=", kind)
		match kind:
			"LOAD_WORLD":
				_load_world(str(parsed.get("dir", "")))
			"LOAD_TEST_SCENE":
				_load_test_scene()
			"AVATAR":
				var cols = parsed.get("colors", {})
				if typeof(cols) == TYPE_DICTIONARY:
					pending_avatar_colors = cols
					_apply_avatar_colors(player_actor, cols)
					if tron_enabled:
						_apply_tron_visual(true)
			"CAMERA":
				camera_mode = str(parsed.get("mode", "CHASE"))
				cam_snapped = true
			"SKY":
				_apply_sky(float(parsed.get("hour", 15.5)), float(parsed.get("haze", 0.25)))
			"CONFETTI":
				if confetti_particles != null:
					confetti_particles.global_position = player_rig.global_position + Vector3(0.0, 3.0, 0.0)
					confetti_particles.restart()
					confetti_particles.emitting = true
			"RIDE_ON":
				if rideon_particles != null:
					rideon_particles.global_position = player_rig.global_position + Vector3(0.0, 2.1, 0.0)
					rideon_particles.restart()
					rideon_particles.emitting = true
			"TRON":
				tron_enabled = bool(parsed.get("enabled", false))
				_apply_tron_visual(tron_enabled)
			"WEATHER":
				rain_enabled = bool(parsed.get("rain", false))
				gravel_enabled = bool(parsed.get("gravel", false))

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
	var r: Dictionary = s.get("rider", {})
	var target_dist: float = float(r.get("distM", rider_dist))
	rider_speed = float(r.get("speedMps", 0.0))
	rider_cadence = float(r.get("cadenceRpm", 0.0))
	if absf(target_dist - rider_dist) > 25.0:
		rider_dist = target_dist
	else:
		rider_dist = lerpf(rider_dist, target_dist, clampf(delta * 8.0, 0.0, 1.0))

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

	# Place player with realistic cornering lean & standing-climb rock
	var lane_r: float = 0.85
	var heading_deg: float = rider_pose["heading"]
	var grade_pct: float = rider_pose["grade"]
	var right_vec := Vector3(cos(deg_to_rad(heading_deg)), 0.0, sin(deg_to_rad(heading_deg)))
	var p_pos: Vector3 = (rider_world + right_vec * lane_r) - floating_origin
	var roll_rad: float = _rider_roll(rider_dist, rider_speed, grade_pct, rider_cadence, float(player_actor.get("crank", 0.0)))
	_place_rig(player_rig, p_pos, heading_deg, grade_pct, roll_rad)
	player_rig.visible = (camera_mode != "HANDLEBAR")

	# Update player 3D label
	if player_label != null:
		var kmh := int(roundf(rider_speed * 3.6))
		player_label.text = "%d km/h" % kmh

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

	# RoboPacer + glowing Holo-Beacon + 3-rider peloton
	if s.has("pacer") and s["pacer"] != null:
		var pc: Dictionary = s["pacer"]
		var pp := _pose_at(float(pc.get("distM", 0.0)))
		var p_right := Vector3(cos(deg_to_rad(pp["heading"])), 0.0, sin(deg_to_rad(pp["heading"])))
		_place_rig(pacer_rig, (pp["pos"] + p_right * 0.85) - floating_origin, pp["heading"], pp["grade"], 0.0)
		if not paused:
			_animate_actor(pacer_actor, delta, float(pc.get("speedMps", 9.0)), float(pc.get("cadenceRpm", 85.0)))
		pacer_rig.visible = true
		if pacer_beacon != null:
			pacer_beacon.position.y = sin(anim_time * 2.8) * 0.14
			pacer_beacon.rotation.y = anim_time * 1.4
		var pack_arr: Array = s.get("pack", [])
		var staggers := [-0.80, 0.72, -0.52]
		for i in range(pack_actors.size()):
			var pa: Dictionary = pack_actors[i]
			var pr: Node3D = pa["root"]
			if i < pack_arr.size():
				var item: Dictionary = pack_arr[i]
				var b_pose := _pose_at(float(item.get("distM", 0.0)))
				var b_right := Vector3(cos(deg_to_rad(b_pose["heading"])), 0.0, sin(deg_to_rad(b_pose["heading"])))
				_place_rig(pr, (b_pose["pos"] + b_right * (0.85 + staggers[i])) - floating_origin, b_pose["heading"], b_pose["grade"], 0.0)
				if not paused:
					var b_spd := float(item.get("speedMps", 8.5))
					_animate_actor(pa, delta, b_spd, clampf(b_spd * 9.0, 65.0, 92.0))
				pr.visible = true
			else:
				pr.visible = false
	else:
		pacer_rig.visible = false
		for pa in pack_actors:
			(pa["root"] as Node3D).visible = false

	# Draft slipstream, rain & gravel dust GPU particles
	if draft_particles != null:
		var drafting: bool = bool(s.get("drafting", false))
		draft_particles.emitting = drafting and not paused
		draft_particles.global_position = p_pos + Vector3(0.0, 1.05, 0.0)
	if rain_particles != null:
		rain_particles.emitting = rain_enabled and not paused
		rain_particles.global_position = p_pos + Vector3(0.0, 7.0, 0.0)
	if gravel_particles != null:
		gravel_particles.emitting = gravel_enabled and not paused and rider_speed > 2.0
		gravel_particles.global_position = p_pos + Vector3(0.0, 0.22, 0.0)

	_update_camera(delta, p_pos, heading_deg, grade_pct)
	_stream_tiles(rider_dist)

# ==============================================================================
# World & Tile Streaming + Visual Enhancement
# ==============================================================================

func _load_world(dir_path: String) -> void:
	world_dir = dir_path
	_clear_tiles()
	var manifest_path := dir_path.path_join("manifest.json")
	print("TrailscapeGodot: _load_world ", manifest_path)
	if not FileAccess.file_exists(manifest_path):
		print("TrailscapeGodot: manifest missing at ", manifest_path)
		if bridge != null:
			bridge.call("notifyFailure", "BAD_WORLD", "manifest.json fehlt: " + manifest_path)
		return
	var f := FileAccess.open(manifest_path, FileAccess.READ)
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
	tiles_meta = data.get("tiles", [])
	print("TrailscapeGodot: loaded track pts=", track_e.size(), " tiles=", tiles_meta.size())
	if track_e.size() >= 2:
		var start_pose := _pose_at(0.0)
		var sw: Vector3 = start_pose["pos"]
		floating_origin = Vector3(roundf(sw.x / 256.0) * 256.0, 0.0, roundf(sw.z / 256.0) * 256.0)
		world_root.position = -floating_origin
		arch_root.position = -floating_origin
	cam_snapped = true
	_place_route_arches()
	_stream_tiles(0.0)
	if bridge != null:
		bridge.call("notifyWorldReady")

func _load_test_scene() -> void:
	_clear_tiles()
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
	tiles_meta = []
	cam_snapped = true
	_place_route_arches()
	if bridge != null:
		bridge.call("notifyWorldReady")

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
			var node: Node3D = loaded_tiles[tid]
			if is_instance_valid(node):
				node.queue_free()
			loaded_tiles.erase(tid)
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
					if scene_node is Node3D:
						var anchor_e := float(t.get("anchorE", 0.0))
						var anchor_n := float(t.get("anchorN", 0.0))
						var anchor_u := float(t.get("anchorU", 0.0))
						var anchor_arr = t.get("anchor", null)
						if typeof(anchor_arr) == TYPE_ARRAY and anchor_arr.size() >= 3:
							anchor_e = float(anchor_arr[0])
							anchor_n = float(anchor_arr[1])
							anchor_u = float(anchor_arr[2])
						scene_node.position = Vector3(anchor_e, anchor_u, -anchor_n)
						_enhance_tile_materials(scene_node)
						if str(tid).begins_with("L0_"):
							_upgrade_tile_trees(scene_node)
						world_root.add_child(scene_node)
						loaded_tiles[tid] = scene_node
						tiles_changed = true
						loaded_now += 1
						if loaded_now >= max_per_frame:
							break

	if tiles_changed:
		_update_coarse_terrain_subs()

func _update_coarse_terrain_subs() -> void:
	# Hide coarse terrain_sub_i_j patches whenever the finer L(level-1) child tile is loaded
	# (mirrors TilePlanner.hiddenSubs with WORLD_LEVEL_FACTOR = 4).
	for tid in loaded_tiles.keys():
		var parts := str(tid).split("_")
		if parts.size() != 3 or not parts[0].begins_with("L"):
			continue
		var level := int(parts[0].substr(1))
		if level < 1:
			continue
		var ix := int(parts[1])
		var iy := int(parts[2])
		var root: Node3D = loaded_tiles[tid]
		if not is_instance_valid(root):
			continue
		var fine_level := level - 1
		for i in range(4):
			for j in range(4):
				var fine_id := "L%d_%d_%d" % [fine_level, ix * 4 + i, iy * 4 + j]
				var sub_name := "terrain_sub_%d_%d" % [i, j]
				var sub := _find_node_by_name(root, sub_name)
				if sub != null:
					sub.visible = not loaded_tiles.has(fine_id)

func _clear_tiles() -> void:
	for node in loaded_tiles.values():
		if is_instance_valid(node):
			node.queue_free()
	loaded_tiles.clear()
	for child in arch_root.get_children():
		child.queue_free()

func _load_surface_detail_textures() -> void:
	var names: Array[String] = ["asphalt", "gravel", "grass", "dirt", "concrete", "stone", "sand"]
	for key in names:
		var path: String = "res://indoor/surface-detail/" + key + ".jpg"
		var bytes: PackedByteArray = FileAccess.get_file_as_bytes(path)
		if bytes.is_empty():
			continue
		var img := Image.new()
		if img.load_jpg_from_buffer(bytes) == OK:
			img.generate_mipmaps()
			detail_textures[key] = ImageTexture.create_from_image(img)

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

func _collect_tree_meshes(node: Node) -> void:
	if node is MeshInstance3D:
		var mi := node as MeshInstance3D
		var n: String = mi.name
		if n.begins_with("x_tree_") and mi.mesh != null:
			# Format: x_tree_<kind>_<variant>_<near|mid>
			var body := n.substr(7)
			var is_near := body.ends_with("_near")
			var is_mid := body.ends_with("_mid")
			if is_near or is_mid:
				var key := body.substr(0, body.length() - (5 if is_near else 4))
				if is_near or not tree_meshes.has(key):
					var mesh_copy: Mesh = mi.mesh.duplicate()
					for s in range(mesh_copy.get_surface_count()):
						var mat := mesh_copy.surface_get_material(s)
						if mat is StandardMaterial3D:
							var sm := (mat as StandardMaterial3D).duplicate() as StandardMaterial3D
							sm.texture_filter = BaseMaterial3D.TEXTURE_FILTER_LINEAR_WITH_MIPMAPS_ANISOTROPIC
							var mname := sm.resource_name.to_lower()
							if "card" in mname or "leave" in mname or sm.transparency != BaseMaterial3D.TRANSPARENCY_DISABLED:
								sm.cull_mode = BaseMaterial3D.CULL_DISABLED
								sm.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA_SCISSOR
								sm.alpha_scissor_threshold = 0.45
								sm.roughness = 0.82
								sm.backlight_enabled = true
								sm.backlight = Color(0.28, 0.40, 0.14)
							else:
								sm.roughness = 0.90
							mesh_copy.surface_set_material(s, sm)
					tree_meshes[key] = mesh_copy
	for c in node.get_children():
		_collect_tree_meshes(c)

func _enhance_tile_materials(node: Node) -> void:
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
				if not (mat is StandardMaterial3D):
					continue
				var sm := mat as StandardMaterial3D
				var mname := sm.resource_name.to_lower()
				sm.texture_filter = BaseMaterial3D.TEXTURE_FILTER_LINEAR_WITH_MIPMAPS_ANISOTROPIC

				if mname == "mat_water" or "water" in mname:
					sm.roughness = 0.08
					sm.metallic = 0.32
					sm.clearcoat_enabled = true
					sm.clearcoat = 0.85
					sm.clearcoat_roughness = 0.08
				elif "tree_cards" in mname or "tree_leaves" in mname:
					sm.cull_mode = BaseMaterial3D.CULL_DISABLED
					sm.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA_SCISSOR
					sm.alpha_scissor_threshold = 0.45
					sm.roughness = 0.82
					sm.backlight_enabled = true
					sm.backlight = Color(0.26, 0.38, 0.14)
				elif mname == "mat_tree_trunk":
					sm.roughness = 0.90
				elif mname == "mat_terrain":
					sm.roughness = 0.92
					sm.metallic = 0.0
					sm.texture_filter = BaseMaterial3D.TEXTURE_FILTER_LINEAR_WITH_MIPMAPS
				elif "building" in mname or "roof" in mname:
					sm.roughness = 0.84
					sm.metallic = 0.04
				elif mname.begins_with("mat_route_") or mname.begins_with("x_mat_road_"):
					if not mname.ends_with("_edge"):
						sm.roughness = 0.80 if "asphalt" in mname else 0.92
						sm.metallic = 0.0

	for c in node.get_children():
		_enhance_tile_materials(c)

func _detail_key_for_material(mname: String) -> String:
	if "asphalt" in mname:
		return "asphalt"
	if "gravel" in mname or "compacted" in mname:
		return "gravel"
	if "cobble" in mname or "paving" in mname or "stone" in mname:
		return "stone"
	if "concrete" in mname or "wood" in mname:
		return "concrete"
	if "dirt" in mname:
		return "dirt"
	if "grass" in mname:
		return "grass"
	if "sand" in mname:
		return "sand"
	return ""

func _upgrade_tile_trees(tile_root: Node3D) -> void:
	if tree_meshes.is_empty():
		return
	var baked_bins: Dictionary = {} # bin_str -> Node3D
	var tree_markers: Array = []
	_scan_tile_tree_nodes(tile_root, baked_bins, tree_markers)
	if baked_bins.is_empty() or tree_markers.is_empty():
		return

	var groups: Dictionary = {} # template_key -> Array[Transform3D]
	var covered_bins: Dictionary = {} # bin_str -> true
	var skipped_bins: Dictionary = {} # bin_str -> true

	for marker in tree_markers:
		var mnode := marker as Node3D
		var parts := mnode.name.substr(8).split("_") # strip "x_treei_"
		if parts.size() < 3:
			continue
		var bin_str: String = parts[parts.size() - 1]
		if not baked_bins.has(bin_str):
			continue
		var kind_var: String = parts[0] + "_" + parts[1]
		if not tree_meshes.has(kind_var):
			skipped_bins[bin_str] = true
			continue
		if not groups.has(kind_var):
			groups[kind_var] = []
		groups[kind_var].append(mnode.transform)
		covered_bins[bin_str] = true

	# Only hide baked bins where all tree markers had valid 3D templates
	var spawned_any := false
	for kind_var in groups.keys():
		var xforms: Array = groups[kind_var]
		if xforms.is_empty():
			continue
		var mm := MultiMesh.new()
		mm.transform_format = MultiMesh.TRANSFORM_3D
		mm.mesh = tree_meshes[kind_var]
		mm.instance_count = xforms.size()
		for i in range(xforms.size()):
			mm.set_instance_transform(i, xforms[i])
		var mmi := MultiMeshInstance3D.new()
		mmi.multimesh = mm
		mmi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_ON
		tile_root.add_child(mmi)
		spawned_any = true

	if spawned_any:
		for bin_str in covered_bins.keys():
			if not skipped_bins.has(bin_str) and baked_bins.has(bin_str):
				(baked_bins[bin_str] as Node3D).visible = false

func _scan_tile_tree_nodes(node: Node, baked_bins: Dictionary, tree_markers: Array) -> void:
	if node is Node3D:
		var n: String = node.name
		if n.begins_with("x_trees_bin_"):
			baked_bins[n.substr(12)] = node
		elif n.begins_with("x_treei_"):
			tree_markers.append(node)
	for c in node.get_children():
		_scan_tile_tree_nodes(c, baked_bins, tree_markers)

# ==============================================================================
# Real 3D Cyclist & Bike Models (rider.glb, rider_lod.glb, ghost.glb)
# ==============================================================================

func _setup_rider_actor(parent: Node3D, res_path: String, translucent: bool, kit_colors: Dictionary) -> Dictionary:
	var actor := {
		"root": parent,
		"is_glb": false,
		"anim": null,
		"wheel_f": null,
		"wheel_r": null,
		"mats": {},
		"frame_orig": [],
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
				_prepare_rider_materials(model, mats, translucent)
				actor["mats"] = mats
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

	# Fallback only if asset bytes are unavailable
	_build_fallback_rider(parent, Color(0.98, 0.42, 0.08), translucent)
	return actor

func _prepare_rider_materials(node: Node, mats: Dictionary, translucent: bool) -> void:
	if node is MeshInstance3D:
		var mi := node as MeshInstance3D
		mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF if translucent else GeometryInstance3D.SHADOW_CASTING_SETTING_ON
		var mesh := mi.mesh
		if mesh != null:
			for s in range(mesh.get_surface_count()):
				var orig := mesh.surface_get_material(s)
				if orig is StandardMaterial3D:
					var sm := (orig as StandardMaterial3D).duplicate() as StandardMaterial3D
					var mname: String = orig.resource_name
					if translucent:
						sm.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
						sm.albedo_color.a = 0.42
						sm.emission_enabled = true
						sm.emission = Color(0.35, 0.80, 1.0)
						sm.emission_energy_multiplier = 0.45
					else:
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
					mi.set_surface_override_material(s, sm)
					if not mats.has(mname):
						mats[mname] = []
					mats[mname].append(sm)
	for c in node.get_children():
		_prepare_rider_materials(c, mats, translucent)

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
			for sm in mats[mname]:
				(sm as StandardMaterial3D).albedo_color = col

func _animate_actor(actor: Dictionary, delta: float, speed_mps: float, cadence_rpm: float) -> void:
	if not actor.get("is_glb", false):
		return
	var crank: float = fposmod(float(actor.get("crank", 0.0)) + (cadence_rpm / 60.0) * delta, 1.0)
	var wheel: float = fposmod(float(actor.get("wheel", 0.0)) + (speed_mps / 2.2) * delta, 1.0)
	actor["crank"] = crank
	actor["wheel"] = wheel

	var ap: AnimationPlayer = actor.get("anim", null)
	if ap != null and ap.has_animation("pedal"):
		if ap.current_animation != "pedal":
			ap.play("pedal")
			ap.pause()
		ap.seek(crank, true)

	var wf: Node3D = actor.get("wheel_f", null)
	if wf != null:
		wf.rotation.x = wheel * TAU
	var wr: Node3D = actor.get("wheel_r", null)
	if wr != null:
		wr.rotation.x = wheel * TAU

func _find_animation_player(node: Node) -> AnimationPlayer:
	if node is AnimationPlayer:
		return node as AnimationPlayer
	for c in node.get_children():
		var found := _find_animation_player(c)
		if found != null:
			return found
	return null

func _find_node_by_name(node: Node, target_name: String) -> Node3D:
	if node is Node3D and node.name == target_name:
		return node as Node3D
	for c in node.get_children():
		var found := _find_node_by_name(c, target_name)
		if found != null:
			return found
	return null

func _apply_tron_visual(enabled: bool) -> void:
	var mats: Dictionary = player_actor.get("mats", {})
	var tron_zones := ["x_mat_frame", "x_mat_frame_accent", "x_mat_gear", "x_mat_bike"]
	var neon := Color(0.0, 0.94, 1.0)
	for zone in tron_zones:
		if not mats.has(zone):
			continue
		for sm in mats[zone]:
			var m := sm as StandardMaterial3D
			if enabled:
				m.albedo_color = neon
				m.emission_enabled = true
				m.emission = neon
				m.emission_energy_multiplier = 2.8
			else:
				m.emission_enabled = false
				m.emission_energy_multiplier = 0.0
	if not enabled and not pending_avatar_colors.is_empty():
		_apply_avatar_colors(player_actor, pending_avatar_colors)

# ==============================================================================
# Track Kinematics, Camera & Atmosphere
# ==============================================================================

func _pose_at(dist_m: float) -> Dictionary:
	var n := track_e.size()
	if n < 2:
		return {"pos": Vector3.ZERO, "heading": 0.0, "grade": 0.0}
	var d := fposmod(dist_m, track_length_m) if (track_loop and track_length_m > 0.0) else clampf(dist_m, 0.0, track_length_m)
	var idx := clampi(int(d / track_step_m), 0, n - 2)
	var t := clampf((d - idx * track_step_m) / maxf(track_step_m, 0.01), 0.0, 1.0)
	var e := lerpf(track_e[idx], track_e[idx + 1], t)
	var nn := lerpf(track_n[idx], track_n[idx + 1], t)
	var u := lerpf(track_u[idx], track_u[idx + 1], t)
	var de := track_e[idx + 1] - track_e[idx]
	var dn := track_n[idx + 1] - track_n[idx]
	var du := track_u[idx + 1] - track_u[idx]
	var horiz := maxf(sqrt(de * de + dn * dn), 0.01)
	var heading := rad_to_deg(atan2(de, dn))
	var grade := clampf((du / horiz) * 100.0, -25.0, 25.0)
	return {"pos": Vector3(e, u, -nn), "heading": heading, "grade": grade}

func _rider_roll(dist_m: float, speed_mps: float, grade_pct: float, cadence_rpm: float, crank: float) -> float:
	var p0 := _pose_at(dist_m - 6.0)
	var p1 := _pose_at(dist_m + 6.0)
	var dh := wrapf(float(p1["heading"]) - float(p0["heading"]), -180.0, 180.0)
	var kappa := deg_to_rad(dh) / 12.0
	var v := clampf(speed_mps, 0.0, 25.0)
	var corner_lean := clampf(-atan(v * v * kappa / 9.81) * 0.55, deg_to_rad(-11.0), deg_to_rad(11.0))
	var climb_w := clampf((grade_pct - 6.0) / 3.0, 0.0, 1.0)
	var cad_w := 1.0 if (cadence_rpm >= 35.0 and cadence_rpm <= 78.0) else 0.0
	var rock := sin(crank * TAU) * deg_to_rad(4.5) * climb_w * cad_w
	return clampf(corner_lean + rock, deg_to_rad(-14.0), deg_to_rad(14.0))

func _place_rig(rig: Node3D, pos: Vector3, heading_deg: float, grade_pct: float, roll_rad: float) -> void:
	rig.position = pos
	var yaw := deg_to_rad(180.0 - heading_deg)
	var pitch := -atan(clampf(grade_pct, -40.0, 40.0) / 100.0)
	rig.basis = Basis(Vector3.UP, yaw) * Basis(Vector3.RIGHT, pitch) * Basis(Vector3.BACK, roll_rad)

func _update_camera(delta: float, rider_pos: Vector3, heading_deg: float, grade_pct: float) -> void:
	var fwd := Vector3(sin(deg_to_rad(heading_deg)), 0.0, -cos(deg_to_rad(heading_deg)))
	var right := Vector3(cos(deg_to_rad(heading_deg)), 0.0, sin(deg_to_rad(heading_deg)))
	var grade_lift := clampf(grade_pct * 0.025, -0.35, 0.45)
	var desired_eye: Vector3
	var desired_target: Vector3
	match camera_mode:
		"HANDLEBAR":
			desired_eye = rider_pos + Vector3(0.0, 1.44, 0.0) + fwd * 0.12
			desired_target = rider_pos + Vector3(0.0, 1.30 + grade_lift, 0.0) + fwd * 24.0
		"DRONE":
			desired_eye = rider_pos - fwd * 14.0 + right * 15.0 + Vector3(0.0, 18.0, 0.0)
			desired_target = rider_pos + fwd * 6.0 + Vector3(0.0, 1.1, 0.0)
		_:
			# Zwift-style dynamic chase camera: close enough to admire bike & rider detail
			desired_eye = rider_pos - fwd * 4.15 + right * 0.18 + Vector3(0.0, 1.92 - grade_lift * 0.35, 0.0)
			desired_target = rider_pos + fwd * 10.5 + Vector3(0.0, 1.18 + grade_lift * 0.5, 0.0)

	if cam_snapped:
		cam_eye = desired_eye
		cam_target = desired_target
		cam_snapped = false
	else:
		var k := 1.0 - exp(-delta / 0.26)
		cam_eye = cam_eye.lerp(desired_eye, k)
		cam_target = cam_target.lerp(desired_target, k)

	camera.position = cam_eye
	camera.look_at(cam_target, Vector3.UP)
	# Speed-reactive FOV sensation on fast descents (55° -> 63°)
	var speed_boost := clampf((rider_speed * 3.6 - 30.0) / 35.0, 0.0, 1.0) * 8.0
	camera.fov = lerpf(camera.fov, 55.0 + speed_boost, clampf(delta * 4.0, 0.0, 1.0))

func _apply_sky(hour: float, haze: float) -> void:
	var is_night := hour < 6.5 or hour > 20.0
	var t := clampf((hour - 6.0) / 14.0, 0.0, 1.0)
	var sun_elev := sin(t * PI) * 52.0 + 12.0
	var sun_azim := lerpf(-72.0, 72.0, t)
	sun_light.rotation_degrees = Vector3(-sun_elev, sun_azim, 0.0)
	var warm := clampf(1.0 - (sun_elev - 12.0) / 28.0, 0.0, 1.0)

	if is_night:
		sun_light.light_color = Color(0.32, 0.42, 0.68)
		sun_light.light_energy = 0.28
	else:
		sun_light.light_color = Color(1.0, lerpf(0.96, 0.82, warm), lerpf(0.90, 0.64, warm))
		sun_light.light_energy = lerpf(1.32, 1.10, warm)

	if headlight != null:
		headlight.visible = is_night
	if taillight != null:
		taillight.visible = is_night

	if world_env.environment != null:
		var env := world_env.environment
		env.fog_density = lerpf(0.00006, 0.00038, clampf(haze, 0.0, 1.0))
		env.ambient_light_source = Environment.AMBIENT_SOURCE_SKY
		env.ambient_light_sky_contribution = 0.28
		env.ambient_light_color = Color(0.20, 0.25, 0.38) if is_night else Color(0.88, 0.90, 0.92)
		env.ambient_light_energy = 0.26 if is_night else 0.56
		if env.sky != null and env.sky.sky_material is ProceduralSkyMaterial:
			var sm := env.sky.sky_material as ProceduralSkyMaterial
			if is_night:
				sm.sky_top_color = Color(0.03, 0.05, 0.14)
				sm.sky_horizon_color = Color(0.08, 0.12, 0.24)
				env.fog_light_color = Color(0.08, 0.11, 0.20)
			else:
				sm.sky_top_color = Color(lerpf(0.14, 0.22, warm), lerpf(0.40, 0.34, warm), lerpf(0.78, 0.62, warm))
				sm.sky_horizon_color = Color(lerpf(0.76, 0.96, warm), lerpf(0.85, 0.76, warm), lerpf(0.94, 0.62, warm))
				env.fog_light_color = sm.sky_horizon_color

# ==============================================================================
# Route Arches, Lights, Holo-Beacon, Labels & Particles
# ==============================================================================

func _place_route_arches() -> void:
	if track_length_m < 200.0:
		return
	_spawn_arch(25.0, Color(0.98, 0.42, 0.08), "START")
	var d := 5000.0
	while d < track_length_m - 250.0:
		_spawn_arch(d, Color(0.08, 0.82, 0.50), "%d KM" % int(roundf(d / 1000.0)))
		d += 5000.0

func _spawn_arch(dist_m: float, accent: Color, banner_text: String) -> void:
	var pose := _pose_at(dist_m)
	var arch := Node3D.new()

	var mat_carbon := StandardMaterial3D.new()
	mat_carbon.albedo_color = Color(0.12, 0.14, 0.18)
	mat_carbon.metallic = 0.45
	mat_carbon.roughness = 0.35

	var mat_glow := StandardMaterial3D.new()
	mat_glow.albedo_color = accent
	mat_glow.emission_enabled = true
	mat_glow.emission = accent
	mat_glow.emission_energy_multiplier = 2.0

	# Sleek cylindrical gantry pillars with accent LED strips
	for side in [-1.0, 1.0]:
		var pillar := MeshInstance3D.new()
		var cm := CylinderMesh.new()
		cm.top_radius = 0.12
		cm.bottom_radius = 0.18
		cm.height = 4.6
		pillar.mesh = cm
		pillar.material_override = mat_carbon
		pillar.position = Vector3(side * 3.1, 2.3, 0.0)
		pillar.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_ON
		arch.add_child(pillar)

		var strip := MeshInstance3D.new()
		var sm := BoxMesh.new()
		sm.size = Vector3(0.06, 3.8, 0.28)
		strip.mesh = sm
		strip.material_override = mat_glow
		strip.position = Vector3(side * 2.94, 2.2, 0.0)
		arch.add_child(strip)

	# Overhead carbon truss + LED banner
	var truss := MeshInstance3D.new()
	var tm := BoxMesh.new()
	tm.size = Vector3(6.5, 0.72, 0.24)
	truss.mesh = tm
	truss.material_override = mat_carbon
	truss.position = Vector3(0.0, 4.35, 0.0)
	truss.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_ON
	arch.add_child(truss)

	var led_bar := MeshInstance3D.new()
	var lm := BoxMesh.new()
	lm.size = Vector3(6.3, 0.12, 0.28)
	led_bar.mesh = lm
	led_bar.material_override = mat_glow
	led_bar.position = Vector3(0.0, 3.98, 0.0)
	arch.add_child(led_bar)

	var lbl := Label3D.new()
	lbl.text = banner_text
	lbl.modulate = Color(1.0, 1.0, 1.0)
	lbl.font_size = 72
	lbl.outline_size = 10
	lbl.pixel_size = 0.0065
	lbl.position = Vector3(0.0, 4.35, -0.15)
	lbl.rotation_degrees = Vector3(0.0, 180.0, 0.0)
	arch.add_child(lbl)

	arch.position = pose["pos"]
	arch.rotation.y = deg_to_rad(180.0 - float(pose["heading"]))
	arch_root.add_child(arch)

func _build_fallback_rider(parent: Node3D, jersey_color: Color, translucent: bool) -> void:
	var mat_kit := StandardMaterial3D.new()
	mat_kit.albedo_color = jersey_color
	mat_kit.roughness = 0.65
	if translucent:
		mat_kit.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	var mat_dark := StandardMaterial3D.new()
	mat_dark.albedo_color = Color(0.10, 0.11, 0.13, 0.55 if translucent else 1.0)
	if translucent:
		mat_dark.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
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
	headlight.light_color = Color(1.0, 0.96, 0.85)
	headlight.light_energy = 5.5
	headlight.spot_range = 34.0
	headlight.spot_angle = 34.0
	headlight.position = Vector3(0.0, 0.96, 0.52)
	headlight.rotation_degrees = Vector3(-12.0, 180.0, 0.0)
	headlight.visible = false
	parent.add_child(headlight)

	taillight = OmniLight3D.new()
	taillight.light_color = Color(1.0, 0.12, 0.12)
	taillight.light_energy = 2.4
	taillight.omni_range = 4.5
	taillight.position = Vector3(0.0, 0.88, -0.58)
	taillight.visible = false
	parent.add_child(taillight)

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
	lbl.font_size = 36
	lbl.outline_size = 8
	lbl.pixel_size = 0.0032
	lbl.position = Vector3(0.0, height_y, 0.0)
	return lbl

func _setup_particles() -> void:
	# Draft slipstream wind streaks
	draft_particles = GPUParticles3D.new()
	draft_particles.amount = 24
	draft_particles.lifetime = 0.45
	draft_particles.emitting = false
	var pm := ParticleProcessMaterial.new()
	pm.direction = Vector3(0.0, 0.0, -1.0)
	pm.initial_velocity_min = 6.0
	pm.initial_velocity_max = 10.0
	pm.gravity = Vector3.ZERO
	draft_particles.process_material = pm
	var streak := BoxMesh.new()
	streak.size = Vector3(0.025, 0.025, 0.65)
	draft_particles.draw_pass_1 = streak
	add_child(draft_particles)

	# Arch crossing confetti burst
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

	# Ride-On golden burst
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

	# Dynamic rain streaks
	rain_particles = GPUParticles3D.new()
	rain_particles.amount = 96
	rain_particles.lifetime = 0.75
	rain_particles.emitting = false
	var rain_m := ParticleProcessMaterial.new()
	rain_m.emission_shape = ParticleProcessMaterial.EMISSION_SHAPE_BOX
	rain_m.emission_box_extents = Vector3(8.0, 1.0, 8.0)
	rain_m.direction = Vector3(0.0, -1.0, -0.25)
	rain_m.initial_velocity_min = 12.0
	rain_m.initial_velocity_max = 16.0
	rain_particles.process_material = rain_m
	var drop := BoxMesh.new()
	drop.size = Vector3(0.015, 0.45, 0.015)
	rain_particles.draw_pass_1 = drop
	add_child(rain_particles)

	# Rear-wheel gravel dust
	gravel_particles = GPUParticles3D.new()
	gravel_particles.amount = 28
	gravel_particles.lifetime = 0.65
	gravel_particles.emitting = false
	var gm := ParticleProcessMaterial.new()
	gm.direction = Vector3(0.0, 0.35, -1.0)
	gm.spread = 28.0
	gm.initial_velocity_min = 1.5
	gm.initial_velocity_max = 3.5
	gm.gravity = Vector3(0.0, -2.0, 0.0)
	gravel_particles.process_material = gm
	var dust := SphereMesh.new()
	dust.radius = 0.07
	gravel_particles.draw_pass_1 = dust
	add_child(gravel_particles)

func _update_stats() -> void:
	var now := Time.get_ticks_msec()
	if now - last_stats_ms >= 1000:
		var fps := float(frame_count) * 1000.0 / maxf(float(now - last_stats_ms), 1.0)
		frame_count = 0
		last_stats_ms = now
		if bridge != null:
			bridge.call("notifyStats", fps, loaded_tiles.size())
