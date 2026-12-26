// Zweiter Durchgang des Laubs: weicher Saum um die opaken Blattkanten.
// gl_compatibility kennt kein alpha_to_coverage; ohne Saum sind Kronen treppig und flimmern.
shader_type spatial;
render_mode cull_disabled, depth_draw_never, specular_disabled;

#define TS_FRINGE
uniform float snow_amount : hint_range(0.0, 1.0) = 0.0;
#include "res://shaders/foliage_body.gdshaderinc"
