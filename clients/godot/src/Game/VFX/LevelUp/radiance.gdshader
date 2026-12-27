// Light spilling from one point: a soft glow and turning rays. The game has no bloom, so an effect brings its own.

shader_type spatial;
render_mode unshaded, blend_add, cull_disabled, depth_draw_never, shadows_disabled;

#include "res://Game/VFX/SkillFx/Shader/Util/billboard.gdshaderinc"

group_uniforms Color;
uniform vec3 primary_color : source_color = vec3(1.0);
uniform vec3 secondary_color : source_color = vec3(1.0, 0.8, 0.4);
uniform float emission = 1.0;

group_uniforms Shape;
uniform float glow : hint_range(0.0, 2.0) = 0.8;
// The higher, the closer the glow stays to the middle.
uniform float falloff : hint_range(0.5, 8.0) = 2.4;
uniform float rays : hint_range(0.0, 2.0) = 0.6;
// Whole numbers, or the rays show a seam.
uniform int many_rays : hint_range(1, 40) = 9;
uniform int few_rays : hint_range(1, 40) = 5;
uniform float ray_sharpness : hint_range(0.5, 8.0) = 2.0;
// Radians per second.
uniform float turn : hint_range(-3.0, 3.0) = 0.35;
uniform float ground_softness : hint_range(0.0, 4.0) = 0.8;

group_uniforms Animation;
uniform float fade_amount : hint_range(0.0, 1.0) = 1.0;

uniform sampler2D depth_texture : hint_depth_texture, repeat_disable, filter_nearest;

void vertex() {
	MODELVIEW_MATRIX = VIEW_MATRIX * facing_camera(MODEL_MATRIX, INV_VIEW_MATRIX);
}

void fragment() {
	vec2 at = UV * 2.0 - 1.0;
	float inwards = max(1.0 - length(at), 0.0);
	float angle = atan(at.y, at.x);

	float ray = (sin(angle * float(many_rays) + TIME * turn * float(many_rays)) * 0.5 + 0.5)
			* (sin(angle * float(few_rays) - TIME * turn * 0.6 * float(few_rays)) * 0.5 + 0.5);
	ray = pow(ray, ray_sharpness) * pow(inwards, 1.4) * smoothstep(1.0, 0.75, inwards);
	float soft = pow(inwards, falloff);
	float value = soft * glow + ray * rays;

	vec4 behind = INV_PROJECTION_MATRIX * vec4(SCREEN_UV * 2.0 - 1.0, textureLod(depth_texture, SCREEN_UV, 0.0).r, 1.0);
	float clearance = VERTEX.z - behind.z / behind.w;

	ALBEDO = mix(secondary_color, primary_color, clamp(value, 0.0, 1.0)) * emission;
	ALPHA = clamp(value, 0.0, 1.0) * fade_amount * smoothstep(0.0, max(ground_softness, 0.001), clearance);
}
