// A sun without light: a black disc with a rim that flickers and throws tongues. Drawn on a quad that faces the camera,
// with the disc filling [code]disc[/code] of it, so rim and tongues have room.

shader_type spatial;
render_mode unshaded, blend_mix, cull_disabled, depth_draw_never, shadows_disabled;

group_uniforms Color;
uniform vec3 primary_color : source_color = vec3(1.0, 0.55, 0.3);
uniform vec3 secondary_color : source_color = vec3(0.95, 0.06, 0.03);
uniform vec3 tertiary_color : source_color = vec3(0.01, 0.0, 0.01);
uniform float emission = 2.5;

group_uniforms Shape;
uniform float disc : hint_range(0.1, 1.0) = 0.5;
uniform float rim_width : hint_range(0.005, 0.3) = 0.05;
uniform sampler2D noise_texture : repeat_enable, filter_linear_mipmap;
// How far the tongues reach over the disc.
uniform float tongues : hint_range(0.0, 1.0) = 0.6;
uniform float flicker_speed = 0.5;

void vertex() {
	float wide = length(MODEL_MATRIX[0].xyz);
	MODELVIEW_MATRIX = VIEW_MATRIX * mat4(INV_VIEW_MATRIX[0] * wide, INV_VIEW_MATRIX[1] * wide, INV_VIEW_MATRIX[2] * wide, MODEL_MATRIX[3]);
}

void fragment() {
	vec2 at = UV * 2.0 - 1.0;
	float away = length(at) / disc;
	float angle = atan(at.y, at.x) / TAU;
	float shiver = texture(noise_texture, vec2(angle * 3.0, TIME * flicker_speed)).r - 0.5;
	float flame = texture(noise_texture, vec2(angle * 2.0 + shiver * 0.1, away * 0.35 - TIME * flicker_speed * 1.3)).r;

	float edge = 1.0 + shiver * 0.07;
	float inside = 1.0 - smoothstep(edge - 0.02, edge, away);
	float rim = exp(-abs(away - edge) / rim_width) * (0.75 + 0.5 * flame);
	float reach = tongues * (0.35 + flame);
	float corona = clamp(1.0 - (away - edge) / max(reach, 0.01), 0.0, 1.0) * (1.0 - inside);
	corona *= smoothstep(0.3, 0.75, flame + corona * 0.35);
	corona *= 1.0 - smoothstep(0.8, 1.0, length(at));

	vec3 fire = mix(secondary_color, primary_color, clamp(rim, 0.0, 1.0));
	ALBEDO = mix(fire * emission, tertiary_color, inside * (1.0 - clamp(rim, 0.0, 1.0)));
	ALPHA = clamp(max(inside, max(rim, corona * 0.85)), 0.0, 1.0);
}
