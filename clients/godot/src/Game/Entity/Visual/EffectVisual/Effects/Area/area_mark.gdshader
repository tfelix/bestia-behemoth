shader_type spatial;
render_mode unshaded, blend_mix, cull_front, depth_draw_never, depth_test_disabled, shadows_disabled;
// Grass marks what it covers, see grass.gdshader. The other shader paints that.
stencil_mode read, compare_not_equal, 1;

#include "res://Game/Entity/Visual/EffectVisual/Effects/Area/area_mark.gdshaderinc"
