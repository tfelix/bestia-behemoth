// The marker where grass is what one sees: laid over the blades, which would cover it or tear its lines into streaks.
shader_type spatial;
render_mode depth_test_disabled;
stencil_mode read, compare_equal, 1;

#include "res://Game/VFX/AreaMarker/area_marker.gdshaderinc"

uniform sampler2D depth_texture : hint_depth_texture, repeat_disable, filter_nearest;

// Grass standing farther than this in front of the marker is on another rise, in metres.
const float BLADES_REACH = 1.6;

void fragment() {
	vec4 seen = INV_PROJECTION_MATRIX * vec4(SCREEN_UV * 2.0 - 1.0, texture(depth_texture, SCREEN_UV).r, 1.0);
	if (seen.z / seen.w - VERTEX.z > BLADES_REACH) {
		discard;
	}

	vec4 color = marker();
	ALBEDO = color.rgb;
	ALPHA = color.a;
}
