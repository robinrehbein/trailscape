shader_type spatial;
render_mode cull_back, depth_draw_never, diffuse_burley, specular_schlick_ggx;

uniform float snow_amount : hint_range(0.0, 1.0) = 0.0;
#define TS_GROUND_FADE
#include "res://shaders/ground_body.gdshaderinc"
