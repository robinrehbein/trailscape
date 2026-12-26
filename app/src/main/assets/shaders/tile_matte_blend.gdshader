shader_type spatial;
render_mode cull_back, depth_draw_never;

uniform float snow_amount : hint_range(0.0, 1.0) = 0.0;
#define TS_BLEND
#include "res://shaders/tile_matte_body.gdshaderinc"
