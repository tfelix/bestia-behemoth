// The marker on everything but grass, whose blades area_marker_grass.gdshader draws it on.
shader_type spatial;
stencil_mode read, compare_not_equal, 1;

#include "res://Game/VFX/AreaMarker/area_marker.gdshaderinc"

void fragment() {
	vec4 color = marker();
	ALBEDO = color.rgb;
	ALPHA = color.a;
}
