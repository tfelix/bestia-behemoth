// The splash of a raindrop where it lands: a glint, and a faint ring spreading flat on the ground.
shader_type spatial;
render_mode unshaded, cull_disabled, depth_draw_never, shadows_disabled;

#include "res://Game/World/Shader/building_cutaway.gdshaderinc"

uniform vec3 colour : source_color = vec3(1.0);
uniform float opacity : hint_range(0.0, 1.0) = 0.5;
uniform float radius_metres = 0.14;

varying flat float v_age;
varying flat float v_outdoors;

void vertex() {
	v_outdoors = 1.0 - cutaway_indoors(MODEL_MATRIX[3].xyz, CAMERA_POSITION_WORLD);
	v_age = clamp(INSTANCE_CUSTOM.y, 0.0, 1.0);
	float radius = radius_metres * mix(0.6, 1.4, INSTANCE_CUSTOM.x) * sqrt(v_age);
	VERTEX = vec3(VERTEX.x, 0.0, VERTEX.y) * 2.0 * radius;
}

void fragment() {
	float reach = length(UV - 0.5) * 2.0;
	float ring = 0.35 * smoothstep(0.6, 0.9, reach) * smoothstep(1.0, 0.9, reach);
	float drop = smoothstep(0.9, 0.0, reach) * (1.0 - v_age);

	ALBEDO = colour;
	ALPHA = opacity * (ring + drop) * (1.0 - v_age) * v_outdoors;
}
