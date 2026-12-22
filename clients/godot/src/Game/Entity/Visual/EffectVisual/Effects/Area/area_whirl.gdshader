// Streaks of air, snow or light circling on an open cylinder of radius 1 and height 1, which is stood on its foot.

shader_type spatial;
render_mode unshaded, blend_mix, cull_disabled, depth_draw_never, shadows_disabled;

group_uniforms Color;
uniform vec3 primary_color : source_color = vec3(1.0);
uniform vec3 secondary_color : source_color = vec3(0.6);
uniform vec3 tertiary_color : source_color = vec3(0.2);
uniform float emission = 1.0;

group_uniforms Shape;
uniform sampler2D noise_texture : repeat_enable, filter_linear_mipmap;
// How often the noise repeats around the cylinder and up it. Few around and many up give rings, the other way rays.
uniform vec2 streaks = vec2(1.0, 1.5);
// The radius at the top over that at the foot.
uniform float flare : hint_range(0.0, 3.0) = 1.0;
// Turns per second.
uniform float turn : hint_range(-3.0, 3.0) = 0.3;
// How far a streak climbs in one turn, over the height.
uniform float climb : hint_range(-2.0, 2.0) = 0.3;
// How much of the noise is left out.
uniform float gaps : hint_range(0.0, 1.0) = 0.5;
uniform float softness : hint_range(0.01, 1.0) = 0.25;
uniform float opacity : hint_range(0.0, 1.0) = 0.5;
// How far up it starts to thin out.
uniform float fades_from : hint_range(0.0, 1.0) = 0.3;
// How much of the wall in front of a body inside is left.
uniform float front : hint_range(0.0, 1.0) = 0.5;

group_uniforms Animation;
uniform float grow_amount : hint_range(0.0, 1.0) = 1.0;
uniform float fade_amount : hint_range(0.0, 1.0) = 1.0;

varying float up;
varying float around;

void vertex() {
	up = VERTEX.y + 0.5;
	around = UV.x;
	VERTEX.xz *= mix(1.0, flare, up * up) * mix(0.6, 1.0, grow_amount);
	VERTEX.y = up * grow_amount;
}

void fragment() {
	// Whole repeats only, or the noise shows a seam where the cylinder closes.
	vec2 at = vec2(around * streaks.x, up * streaks.y - around * climb * streaks.x);
	float coarse = texture(noise_texture, at + vec2(TIME * turn, 0.0)).r;
	float fine = texture(noise_texture, at * vec2(2.0, 2.0) + vec2(TIME * turn * 2.7, 0.37)).r;
	float cloud = mix(coarse, fine, 0.4);

	float streak = smoothstep(gaps, gaps + softness, cloud);
	float body = smoothstep(0.0, 0.08, up) * (1.0 - smoothstep(fades_from, 1.0, up));
	float value = streak * body;

	ALBEDO = mix(mix(tertiary_color, secondary_color, smoothstep(0.0, 0.5, value)), primary_color, value * value) * emission;
	ALPHA = value * opacity * fade_amount * (FRONT_FACING ? front : 1.0);
}
