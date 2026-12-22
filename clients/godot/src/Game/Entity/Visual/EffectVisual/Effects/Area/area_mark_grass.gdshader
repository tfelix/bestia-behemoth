shader_type spatial;
render_mode unshaded, blend_mix, cull_front, depth_draw_never, depth_test_disabled, shadows_disabled;
// Only where grass is what one sees, see grass.gdshader.
stencil_mode read, compare_equal, 1;

#define ON_GRASS
#include "res://Game/Entity/Visual/EffectVisual/Effects/Area/area_mark.gdshaderinc"
