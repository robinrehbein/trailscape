extends Node3D
## Trailscape Godot 4 Indoor World Controller
## Streams real-world glTF 2.0 (.glb) tiles via GLTFDocument, animates the
## player, ghost, RoboPacer (+ glowing Holo-Beacon & 3-rider peloton), renders
## floating 3D Label3D nameplates, 3D Start/KOM/Sprint arches, and GPU particles.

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
var cam_eye: Vector3 = Vector3(0.0, 2.6, 6.0)
var cam_target: Vector3 = Vector3.ZERO
var cam_snapped: bool = true

var rider_dist: float = 0.0
var rider_speed: float = 0.0
var rider_cadence: float = 0.0
var crank_phase: float = 0.0
var wheel_phase: float = 0.0
var anim_time: float = 0.0

var player_label: Label3D = null
var pacer_label: Label3D = null
var ghost_label: Label3D = null
var pacer_beacon: Node3D = null
var pack_rigs: Array = []
var draft_particles: GPUParticles3D = null
var confetti_particles: GPUParticles3D = null
var rideon_particles: GPUParticles3D = null
var rain_particles: GPUParticles3D = null
var gravel_particles: GPUParticles3D = null
var headlight: SpotLight3D = null
var taillight: OmniLight3D = null
var player_frame_mesh: MeshInstance3D = null
var tron_enabled: bool = false
var rain_enabled: bool = false
var gravel_enabled: bool = false
var last_stats_ms: int = 0
var frame_count: int = 0

func _ready() -> void:
	if Engine.has_singleton("TrailscapeBridge"):
		bridge = Engine.get_singleton("TrailscapeBridge")
	player_frame_mesh = _build_rider_visual(player_rig, Color(0.98, 0.42, 0.08), false)
	_setup_bike_lights(player_rig)
	_build_rider_visual(ghost_rig, Color(0.35, 0.82, 1.0, 0.55), true)
	_build_rider_visual(pacer_rig, Color(0.96, 0.62, 0.04), false)
	pacer_beacon = _build_holo_beacon(Color(0.96, 0.62, 0.04))
	pacer_rig.add_child(pacer_beacon)

	player_label = _make_label3d("You", Color(1.0, 1.0, 1.0), 2.15)
	player_rig.add_child(player_label)
	pacer_label = _make_label3d("RoboPacer", Color(1.0, 0.82, 0.25), 2.35)
	pacer_rig.add_child(pacer_label)
	ghost_label = _make_label3d("Ghost", Color(0.55, 0.90, 1.0), 2.15)
	ghost_rig.add_child(ghost_label)

	var pack_colors := [Color(0.16, 0.52, 0.92), Color(0.88, 0.24, 0.22), Color(0.14, 0.72, 0.44)]
	for i in range(3):
		var rig := Node3D.new()
		_build_rider_visual(rig, pack_colors[i], false)
		rig.visible = false
		pack_root.add_child(rig)
		pack_rigs.append(rig)

	_setup_particles()
	print("TrailscapeGodot: _ready complete, bridge=", bridge != null, " hasPoll=", bridge != null and bridge.has_method("pollCommandJson"))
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
	for _i in range(8):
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
			"CAMERA":
				camera_mode = str(parsed.get("mode", "CHASE"))
				cam_snapped = true
			"SKY":
				_apply_sky(float(parsed.get("hour", 15.5)), float(parsed.get("haze", 0.3)))
			"CONFETTI":
				if confetti_particles != null:
					confetti_particles.global_position = player_rig.global_position + Vector3(0.0, 3.2, 0.0)
					confetti_particles.restart()
					confetti_particles.emitting = true
			"RIDE_ON":
				if rideon_particles != null:
					rideon_particles.global_position = player_rig.global_position + Vector3(0.0, 2.2, 0.0)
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
		crank_phase = fmod(crank_phase + (rider_cadence / 60.0) * delta, 1.0)
		wheel_phase = fmod(wheel_phase + (rider_speed / 2.2) * delta, 1.0)

	if track_e.size() < 2:
		return

	# Floating origin recenter every 1500 m
	var rider_pose := _pose_at(rider_dist)
	var rider_world: Vector3 = rider_pose["pos"]
	if (rider_world - floating_origin).length() > 1500.0:
		floating_origin = Vector3(roundf(rider_world.x / 256.0) * 256.0, 0.0, roundf(rider_world.z / 256.0) * 256.0)
		world_root.position = -floating_origin
		arch_root.position = -floating_origin

	# Place player with cornering lean & standing-climb rock
	var lane_r: float = 0.9
	var heading_deg: float = rider_pose["heading"]
	var grade_pct: float = rider_pose["grade"]
	var right_vec := Vector3(cos(deg_to_rad(heading_deg)), 0.0, sin(deg_to_rad(heading_deg)))
	var p_pos: Vector3 = (rider_world + right_vec * lane_r) - floating_origin
	var roll_rad: float = _rider_roll(rider_dist, rider_speed, grade_pct, rider_cadence, crank_phase)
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
		_place_rig(ghost_rig, (gp["pos"] - g_right * 0.9) - floating_origin, gp["heading"], gp["grade"], 0.0)
		ghost_rig.visible = true
	else:
		ghost_rig.visible = false

	# RoboPacer + glowing Holo-Beacon + 3-rider peloton
	if s.has("pacer") and s["pacer"] != null:
		var pc: Dictionary = s["pacer"]
		var pp := _pose_at(float(pc.get("distM", 0.0)))
		var p_right := Vector3(cos(deg_to_rad(pp["heading"])), 0.0, sin(deg_to_rad(pp["heading"])))
		_place_rig(pacer_rig, (pp["pos"] + p_right * 0.9) - floating_origin, pp["heading"], pp["grade"], 0.0)
		pacer_rig.visible = true
		if pacer_beacon != null:
			pacer_beacon.position.y = sin(anim_time * 2.8) * 0.16
			pacer_beacon.rotation.y = anim_time * 1.4
		var pack_arr: Array = s.get("pack", [])
		var staggers := [-0.85, 0.75, -0.55]
		for i in range(pack_rigs.size()):
			var pr: Node3D = pack_rigs[i]
			if i < pack_arr.size():
				var item: Dictionary = pack_arr[i]
				var b_pose := _pose_at(float(item.get("distM", 0.0)))
				var b_right := Vector3(cos(deg_to_rad(b_pose["heading"])), 0.0, sin(deg_to_rad(b_pose["heading"])))
				_place_rig(pr, (b_pose["pos"] + b_right * (0.9 + staggers[i])) - floating_origin, b_pose["heading"], b_pose["grade"], 0.0)
				pr.visible = true
			else:
				pr.visible = false
	else:
		pacer_rig.visible = false
		for pr in pack_rigs:
			pr.visible = false

	# Draft slipstream, rain & gravel dust GPU particles
	if draft_particles != null:
		var drafting: bool = bool(s.get("drafting", false))
		draft_particles.emitting = drafting and not paused
		draft_particles.global_position = p_pos + Vector3(0.0, 1.1, 0.0)
	if rain_particles != null:
		rain_particles.emitting = rain_enabled and not paused
		rain_particles.global_position = p_pos + Vector3(0.0, 7.0, 0.0)
	if gravel_particles != null:
		gravel_particles.emitting = gravel_enabled and not paused and rider_speed > 2.0
		gravel_particles.global_position = p_pos + Vector3(0.0, 0.25, 0.0)

	_update_camera(delta, p_pos, heading_deg, grade_pct)
	_stream_tiles(rider_dist)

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
				if local_d >= float(r[0]) - 80.0 and local_d <= float(r[1]) + 220.0:
					needed[tid] = t
					break

	# Unload unneeded
	for tid in loaded_tiles.keys():
		if not needed.has(tid):
			var node: Node3D = loaded_tiles[tid]
			if is_instance_valid(node):
				node.queue_free()
			loaded_tiles.erase(tid)

	# Load up to 4 tiles per frame initially, then 1 per frame to keep 60 FPS smooth
	var max_per_frame := 4 if loaded_tiles.size() < 4 else 1
	var loaded_now := 0
	for tid in needed.keys():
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
						world_root.add_child(scene_node)
						loaded_tiles[tid] = scene_node
						loaded_now += 1
						if loaded_now >= max_per_frame:
							break

func _clear_tiles() -> void:
	for node in loaded_tiles.values():
		if is_instance_valid(node):
			node.queue_free()
	loaded_tiles.clear()
	for child in arch_root.get_children():
		child.queue_free()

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
	var desired_eye: Vector3
	var desired_target: Vector3
	match camera_mode:
		"HANDLEBAR":
			desired_eye = rider_pos + Vector3(0.0, 1.46, 0.0) - fwd * 0.25
			desired_target = rider_pos + Vector3(0.0, 1.32, 0.0) + fwd * 22.0
		"DRONE":
			desired_eye = rider_pos - fwd * 16.0 + right * 18.0 + Vector3(0.0, 22.0, 0.0)
			desired_target = rider_pos + fwd * 8.0 + Vector3(0.0, 1.2, 0.0)
		_:
			desired_eye = rider_pos - fwd * 5.6 + Vector3(0.0, 2.35, 0.0)
			desired_target = rider_pos + fwd * 14.0 + Vector3(0.0, 1.25, 0.0)

	if cam_snapped:
		cam_eye = desired_eye
		cam_target = desired_target
		cam_snapped = false
	else:
		var k := 1.0 - exp(-delta / 0.30)
		cam_eye = cam_eye.lerp(desired_eye, k)
		cam_target = cam_target.lerp(desired_target, k)

	camera.position = cam_eye
	camera.look_at(cam_target, Vector3.UP)
	# Speed-reactive FOV sensation on fast descents (58° -> 66°)
	var speed_boost := clampf((rider_speed * 3.6 - 30.0) / 35.0, 0.0, 1.0) * 8.0
	camera.fov = lerpf(camera.fov, 58.0 + speed_boost, clampf(delta * 4.0, 0.0, 1.0))

func _apply_sky(hour: float, haze: float) -> void:
	var is_night := hour < 6.5 or hour > 20.0
	var t := clampf((hour - 6.0) / 14.0, 0.0, 1.0)
	var sun_elev := sin(t * PI) * 55.0 + 10.0
	var sun_azim := lerpf(-75.0, 75.0, t)
	sun_light.rotation_degrees = Vector3(-sun_elev, sun_azim, 0.0)
	var warm := clampf(1.0 - (sun_elev - 10.0) / 30.0, 0.0, 1.0)
	if is_night:
		sun_light.light_color = Color(0.28, 0.36, 0.58)
		sun_light.light_energy = 0.25
	else:
		sun_light.light_color = Color(1.0, lerpf(0.98, 0.84, warm), lerpf(0.94, 0.68, warm))
		sun_light.light_energy = 1.65
	if headlight != null:
		headlight.visible = is_night
	if taillight != null:
		taillight.visible = is_night
	if world_env.environment != null:
		world_env.environment.fog_density = lerpf(0.00005, 0.00045, clampf(haze, 0.0, 1.0))
		world_env.environment.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR
		world_env.environment.ambient_light_color = Color(0.20, 0.26, 0.42) if is_night else Color(0.96, 0.97, 0.99)
		world_env.environment.ambient_light_energy = 0.25 if is_night else 0.85

func _place_route_arches() -> void:
	if track_length_m < 200.0:
		return
	_spawn_arch(25.0, Color(0.98, 0.42, 0.08)) # Start/Finish Orange
	var d := 5000.0
	while d < track_length_m - 250.0:
		_spawn_arch(d, Color(0.08, 0.80, 0.48)) # 5 km Sprint Green
		d += 5000.0

func _spawn_arch(dist_m: float, accent: Color) -> void:
	var pose := _pose_at(dist_m)
	var arch := Node3D.new()
	var mat_dark := StandardMaterial3D.new()
	mat_dark.albedo_color = Color(0.10, 0.12, 0.16)
	var mat_glow := StandardMaterial3D.new()
	mat_glow.albedo_color = accent
	mat_glow.emission_enabled = true
	mat_glow.emission = accent
	mat_glow.emission_energy_multiplier = 2.2

	for side in [-1.0, 1.0]:
		var p := MeshInstance3D.new()
		var bm := BoxMesh.new()
		bm.size = Vector3(0.32, 4.6, 0.32)
		p.mesh = bm
		p.material_override = mat_dark
		p.position = Vector3(side * 3.2, 2.3, 0.0)
		arch.add_child(p)

	var top := MeshInstance3D.new()
	var tm := BoxMesh.new()
	tm.size = Vector3(6.8, 0.75, 0.28)
	top.mesh = tm
	top.material_override = mat_glow
	top.position = Vector3(0.0, 4.2, 0.0)
	arch.add_child(top)

	arch.position = pose["pos"]
	arch.rotation.y = deg_to_rad(180.0 - float(pose["heading"]))
	arch_root.add_child(arch)

func _build_rider_visual(parent: Node3D, jersey_color: Color, translucent: bool) -> MeshInstance3D:
	var mat_kit := StandardMaterial3D.new()
	mat_kit.albedo_color = jersey_color
	mat_kit.roughness = 0.65
	if translucent:
		mat_kit.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	var mat_dark := StandardMaterial3D.new()
	mat_dark.albedo_color = Color(0.10, 0.11, 0.13, 0.55 if translucent else 1.0)
	if translucent:
		mat_dark.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA

	# Bike frame + wheels
	var frame := MeshInstance3D.new()
	var fm := BoxMesh.new()
	fm.size = Vector3(0.14, 0.58, 1.15)
	frame.mesh = fm
	frame.material_override = mat_dark
	frame.position = Vector3(0.0, 0.55, 0.0)
	parent.add_child(frame)

	# Cyclist torso
	var torso := MeshInstance3D.new()
	var bm := CapsuleMesh.new()
	bm.radius = 0.18
	bm.height = 0.62
	torso.mesh = bm
	torso.material_override = mat_kit
	torso.position = Vector3(0.0, 1.25, -0.05)
	torso.rotation_degrees = Vector3(38.0, 0.0, 0.0)
	parent.add_child(torso)

	# Helmet
	var head := MeshInstance3D.new()
	var sm := SphereMesh.new()
	sm.radius = 0.13
	head.mesh = sm
	head.material_override = mat_kit
	head.position = Vector3(0.0, 1.62, 0.18)
	parent.add_child(head)
	return frame

func _setup_bike_lights(parent: Node3D) -> void:
	headlight = SpotLight3D.new()
	headlight.light_color = Color(1.0, 0.96, 0.85)
	headlight.light_energy = 5.5
	headlight.spot_range = 32.0
	headlight.spot_angle = 34.0
	headlight.position = Vector3(0.0, 1.05, 0.55)
	headlight.rotation_degrees = Vector3(-12.0, 180.0, 0.0)
	headlight.visible = false
	parent.add_child(headlight)

	taillight = OmniLight3D.new()
	taillight.light_color = Color(1.0, 0.12, 0.12)
	taillight.light_energy = 2.4
	taillight.omni_range = 4.5
	taillight.position = Vector3(0.0, 0.92, -0.62)
	taillight.visible = false
	parent.add_child(taillight)

func _apply_tron_visual(enabled: bool) -> void:
	if player_frame_mesh == null:
		return
	var mat := StandardMaterial3D.new()
	if enabled:
		var neon := Color(0.0, 0.94, 1.0)
		mat.albedo_color = neon
		mat.emission_enabled = true
		mat.emission = neon
		mat.emission_energy_multiplier = 3.2
	else:
		mat.albedo_color = Color(0.10, 0.11, 0.13)
	player_frame_mesh.material_override = mat

func _build_holo_beacon(color: Color) -> Node3D:
	var root := Node3D.new()
	var mat := StandardMaterial3D.new()
	mat.albedo_color = color
	mat.emission_enabled = true
	mat.emission = color
	mat.emission_energy_multiplier = 3.0
	mat.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA

	var crystal := MeshInstance3D.new()
	var cm := BoxMesh.new()
	cm.size = Vector3(0.36, 0.52, 0.36)
	crystal.mesh = cm
	crystal.material_override = mat
	crystal.position = Vector3(0.0, 2.85, 0.0)
	root.add_child(crystal)

	var beam := MeshInstance3D.new()
	var bm := CylinderMesh.new()
	bm.top_radius = 0.05
	bm.bottom_radius = 0.05
	bm.height = 2.2
	beam.mesh = bm
	beam.material_override = mat
	beam.position = Vector3(0.0, 3.0, 0.0)
	root.add_child(beam)
	return root

func _make_label3d(text_val: String, color: Color, height_y: float) -> Label3D:
	var lbl := Label3D.new()
	lbl.text = text_val
	lbl.modulate = color
	lbl.billboard = BaseMaterial3D.BILLBOARD_ENABLED
	lbl.font_size = 42
	lbl.outline_size = 8
	lbl.pixel_size = 0.0045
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
	streak.size = Vector3(0.03, 0.03, 0.65)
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
	quad.size = Vector3(0.12, 0.12, 0.02)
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
	rmesh.size = Vector3(0.10, 0.10, 0.10)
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
	dust.radius = 0.08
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
