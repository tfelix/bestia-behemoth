// The torn arcs of the pressure wave: a ring facing the camera, cut into slashes that thin out as it grows.

shader_type spatial;

render_mode unshaded, blend_mix, depth_draw_never, cull_disabled, shadows_disabled, fog_disabled;

#include "res://Game/VFX/Explosion/explosion_noise.gdshaderinc"

uniform vec3 colour : source_color = vec3(1.0, 0.93, 0.7);
uniform vec3 edge_colour : source_color = vec3(1.0, 0.6, 0.2);
uniform float energy : hint_range(0.0, 8.0) = 1.5;
uniform float thickness : hint_range(0.01, 0.5) = 0.05;
uniform float slashes : hint_range(0.5, 12.0) = 1.9;

// 0 as the wave leaves the centre, 1 once it is gone.
instance uniform float progress : hint_range(0.0, 1.0) = 0.0;
instance uniform float seed : hint_range(0.0, 1.0) = 0.0;

void vertex() {
	float size = length(MODEL_MATRIX[0].xyz);
	vec3 centre = (VIEW_MATRIX * vec4(MODEL_MATRIX[3].xyz, 1.0)).xyz;
	MODELVIEW_MATRIX = mat4(
		vec4(size, 0.0, 0.0, 0.0), vec4(0.0, size, 0.0, 0.0), vec4(0.0, 0.0, size, 0.0), vec4(centre, 1.0));
}

// How far inside a slash the point is, as a share of the slash's half width. Negative outside.
float arc(vec2 disc, float radius, float salt) {
	float from_centre = length(disc);
	vec2 bearing = disc / max(from_centre, 0.0001);
	float torn = explosion_value_noise(vec3(bearing * slashes, salt + seed * 60.0));
	float half_width = thickness * (1.0 - progress * 0.5) * smoothstep(mix(0.2, 0.75, progress), 0.9, torn);
	float wobble = (explosion_value_noise(vec3(bearing * 1.5, salt * 3.0 + seed * 20.0)) - 0.5) * 0.25;
	return half_width <= 0.001 ? -1.0 : 1.0 - abs(from_centre - radius - wobble) / half_width;
}

void fragment() {
	vec2 disc = UV * 2.0 - 1.0;
	float reach = 1.0 - pow(1.0 - progress, 3.0);
	float inside = max(arc(disc, mix(0.2, 0.88, reach), 3.0), arc(disc, mix(0.1, 0.68, reach), 9.0));

	ALBEDO = mix(edge_colour, colour, smoothstep(0.0, 0.5, inside)) * energy;
	ALPHA = step(0.001, progress) * step(progress, 0.999) * smoothstep(0.0, 0.15, inside);
}
