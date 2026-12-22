// A whirlwind: ribbons that race around a funnel. Drawn on an open cylinder of radius 1 and height 1, which the profile
// bends into shape, so every size and every shape of funnel is the same mesh. Several shells inside each other, each
// turning at its own speed, give it depth.

shader_type spatial;
render_mode unshaded, blend_mix, cull_disabled, depth_draw_never, shadows_disabled;

group_uniforms Color;
uniform vec3 primary_color : source_color = vec3(1.0);
uniform vec3 secondary_color : source_color = vec3(0.6);
uniform vec3 tertiary_color : source_color = vec3(0.2);
uniform float emission = 1.0;

group_uniforms Funnel;
uniform float height = 4.0;
uniform float radius = 1.6;
// Radius from the foot, on the left, to the top.
uniform sampler2D profile : repeat_disable;
// How far it bends to the sides, over its radius, and how fast.
uniform float sway : hint_range(0.0, 1.0) = 0.2;
uniform float sway_speed = 2.2;

group_uniforms Ribbons;
uniform sampler2D noise_texture : repeat_enable, filter_linear_mipmap;
// How often the noise repeats around the funnel and up it. Few around and many up give long ribbons.
uniform vec2 ribbons = vec2(1.0, 3.0);
// Turns per second.
uniform float turn : hint_range(-4.0, 4.0) = 1.1;
// How far a ribbon climbs in one turn, in repeats of the noise.
uniform int climb : hint_range(-4, 4) = 1;
uniform float gaps : hint_range(0.0, 1.0) = 0.45;
uniform float softness : hint_range(0.01, 1.0) = 0.12;
uniform float opacity : hint_range(0.0, 1.0) = 0.9;
// How much of the wall in front of a body inside is left.
uniform float front : hint_range(0.0, 1.0) = 0.7;
// Tears the upper edge into flames.
uniform float tongues : hint_range(0.0, 1.0) = 0.0;

group_uniforms Animation;
uniform float amount : hint_range(0.0, 1.0) = 1.0;

varying float up;
varying float around;

void vertex() {
	up = VERTEX.y + 0.5;
	around = UV.x;
	float wide = textureLod(profile, vec2(up, 0.5), 0.0).r * radius * mix(0.35, 1.0, amount);
	vec2 bent = vec2(sin(TIME * sway_speed + up * 4.0), cos(TIME * sway_speed * 0.8 + up * 3.2)) * sway * radius * up;
	VERTEX.xz = VERTEX.xz * wide + bent;
	VERTEX.y = up * height * mix(0.2, 1.0, amount);
}

void fragment() {
	vec2 at = vec2(around * ribbons.x + TIME * turn, up * ribbons.y - around * float(climb));
	float broad = texture(noise_texture, at).r;
	float fine = texture(noise_texture, vec2(at.x * 2.0 + TIME * turn * 0.7, at.y * 3.0)).r;
	float cloud = broad * 0.65 + fine * 0.35;

	float torn = mix(gaps, 1.0, smoothstep(1.0 - 0.6 * tongues, 1.0, up) * tongues) + (1.0 - amount) * 0.6;
	float ribbon = smoothstep(torn, torn + softness, cloud);
	float core = smoothstep(torn + softness, torn + softness * 2.5, cloud);
	float body = smoothstep(0.0, 0.04, up) * (1.0 - smoothstep(0.82, 1.0, up));

	ALBEDO = mix(mix(tertiary_color, secondary_color, ribbon), primary_color, core) * emission;
	ALPHA = ribbon * body * opacity * smoothstep(0.0, 0.3, amount) * (FRONT_FACING ? front : 1.0);
}
