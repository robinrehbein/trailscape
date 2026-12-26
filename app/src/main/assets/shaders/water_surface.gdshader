shader_type spatial;
render_mode cull_back, depth_draw_always;

#define TS_SCREEN_REFLECTIONS
#include "res://shaders/water_body.gdshaderinc"
