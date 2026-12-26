shader_type spatial;
render_mode cull_disabled, depth_draw_opaque, specular_disabled;

uniform float snow_amount : hint_range(0.0, 1.0) = 0.0;
#include "res://shaders/foliage_body.gdshaderinc"
