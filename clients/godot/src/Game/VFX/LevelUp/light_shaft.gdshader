// Rays standing on an open cylinder of radius 1 and height 1, as light through clouds. It has no walls: the rays thin out
// where the cylinder turns away from the eye.

shader_type spatial;
render_mode unshaded, blend_add, cull_disabled, depth_draw_never, shadows_disabled;

group_uniforms Color;
uniform vec3 primary_color : source_color = vec3(1.0);
uniform vec3 secondary_color : source_color = vec3(1.0, 0.8, 0.4);
uniform float emission = 1.0;

group_uniforms Shape;
uniform sampler2D noise_texture : repeat_enable, filter_linear_mipmap;
// Whole numbers, or the noise shows a seam where the cylinder closes.
uniform float rays : hint_range(1.0, 20.0) = 4.0;
uniform float ray_contrast : hint_range(0.0, 1.0) = 0.7;
// The radius at the top over that at the foot.
uniform float flare : hint_range(0.0, 3.0) = 1.0;
// Turns per second.
uniform float turn : hint_range(-1.0, 1.0) = 0.05;
// How far up the light starts to thin out.
uniform float fades_from : hint_range(0.0, 1.0) = 0.1;
// How much of the light in front of a body inside is left.
uniform float front : hint_range(0.0, 1.0) = 0.4;
uniform float opacity : hint_range(0.0, 1.0) = 0.6;

group_uniforms Animation;
uniform float fade_amount : hint_range(0.0, 1.0) = 1.0;

varying float up;

void vertex() {
	up = VERTEX.y + 0.5;
	VERTEX.xz *= mix(1.0, flare, up);
	VERTEX.y = up;
}

void fragment() {
	float wide = texture(noise_texture, vec2(UV.x * rays + TIME * turn, up * 0.04)).r;
	float fine = texture(noise_texture, vec2(UV.x * rays * 3.0 - TIME * turn * 2.0, 0.4 + up * 0.03)).r;
	float ray = mix(1.0, smoothstep(0.3, 0.75, wide * 0.6 + fine * 0.4) * 1.6, ray_contrast);
	float turned_away = smoothstep(0.0, 0.8, abs(dot(NORMAL, VIEW)));
	float value = clamp(ray * turned_away * (1.0 - smoothstep(fades_from, 1.0, up)), 0.0, 1.0);

	ALBEDO = mix(secondary_color, primary_color, value * value) * emission;
	ALPHA = value * opacity * fade_amount * (FRONT_FACING ? front : 1.0);
}
