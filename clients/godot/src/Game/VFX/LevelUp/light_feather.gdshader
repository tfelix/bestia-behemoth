// A feather as a particle. It rocks and rolls on its way down but never shows its thin side for long.

shader_type spatial;
render_mode unshaded, blend_mix, cull_disabled, depth_draw_never, shadows_disabled;

#include "res://Game/VFX/SkillFx/Shader/Util/billboard.gdshaderinc"

group_uniforms Color;
uniform vec3 primary_color : source_color = vec3(1.0);
uniform vec3 secondary_color : source_color = vec3(1.0, 0.85, 0.5);
uniform vec3 tertiary_color : source_color = vec3(0.8, 0.5, 0.15);
uniform float emission = 1.0;

group_uniforms Motion;
uniform float rocking : hint_range(0.0, 10.0) = 2.2;
// In radians.
uniform float roll : hint_range(0.0, 1.5) = 1.0;

const float SHAFT_AT = 0.42;

mat3 turned_by(vec3 angle) {
	vec3 s = sin(angle);
	vec3 c = cos(angle);
	return mat3(vec3(c.z, s.z, 0.0), vec3(-s.z, c.z, 0.0), vec3(0.0, 0.0, 1.0))
			* mat3(vec3(c.y, 0.0, -s.y), vec3(0.0, 1.0, 0.0), vec3(s.y, 0.0, c.y))
			* mat3(vec3(1.0, 0.0, 0.0), vec3(0.0, c.x, s.x), vec3(0.0, -s.x, c.x));
}

void vertex() {
	float chance = fract(float(INSTANCE_ID) * 0.618034);
	float swing = TIME * rocking * mix(0.7, 1.3, chance) + chance * 40.0;
	VERTEX = turned_by(vec3(sin(swing * 1.3) * roll, sin(swing) * roll * 0.8, chance * 60.0 + sin(swing * 0.6) * 0.9)) * VERTEX;
	MODELVIEW_MATRIX = VIEW_MATRIX * facing_camera(MODEL_MATRIX, INV_VIEW_MATRIX);
}

void fragment() {
	float along = 1.0 - UV.y;
	float to_edge = min(UV.x, 1.0 - UV.x) * 2.0;
	vec3 color = mix(primary_color, secondary_color, 0.55 * smoothstep(0.3, 1.0, along));
	color = mix(color, tertiary_color, 0.45 * (1.0 - smoothstep(0.0, 0.3, to_edge)));
	ALBEDO = color * emission;
	float shaft = 1.0 - smoothstep(0.02, 0.09, abs(UV.x - SHAFT_AT));
	ALBEDO = mix(ALBEDO, secondary_color * emission, shaft * 0.6);
	ALPHA = COLOR.a * smoothstep(0.0, fwidth(to_edge) * 1.5, to_edge);
}
