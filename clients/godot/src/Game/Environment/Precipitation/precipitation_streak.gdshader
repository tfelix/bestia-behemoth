// Draws a drop, flake or grain as it smears along its path while the shutter is open: a soft dot when it is
// slow, a tapered streak when it is fast.
shader_type spatial;
render_mode unshaded, cull_disabled, depth_draw_never, shadows_disabled;

#include "res://Game/World/Shader/building_cutaway.gdshaderinc"

// Set by the field from the light in the air, so it is as dark as the hour.
uniform vec3 colour : source_color = vec3(1.0);
uniform float opacity : hint_range(0.0, 1.0) = 0.5;
uniform float glow = 1.0;
uniform vec3 travel = vec3(0.0, -1.0, 0.0);
uniform float width_metres = 0.02;
uniform float exposure_seconds = 0.04;

// Thinner than this shimmers, so a thinner streak is drawn this wide and fainter instead.
uniform float min_width_pixels = 1.4;

// Shortest a streak coming straight at the camera may get, as a share of its length.
uniform float min_foreshortening : hint_range(0.0, 1.0) = 0.35;

// Faded out by the first distance and full at the second, or one at the lens covers the picture.
uniform vec2 lens_fade_metres = vec2(2.0, 6.0);

// How much of the edge is soft, 0 hard to 1 all of it.
uniform float softness : hint_range(0.05, 1.0) = 0.8;

// Left out where the player looks into the building they are in.
uniform bool stays_outdoors = true;

varying flat vec2 v_size;
varying flat float v_alpha;

void vertex() {
	vec3 centre = MODEL_MATRIX[3].xyz;
	vec3 to_eye = CAMERA_POSITION_WORLD - centre;
	float distance_metres = max(length(to_eye), 0.01);
	to_eye /= distance_metres;

	// Laid along the path as seen from here, so the field converges like rain does rather than staying parallel.
	vec3 axis = normalize(travel);
	vec3 across_view = axis - to_eye * dot(axis, to_eye);
	float seen = length(across_view);
	vec3 along = seen > 0.001 ? across_view / seen : INV_VIEW_MATRIX[1].xyz;
	vec3 side = cross(to_eye, along);

	float width = width_metres * INSTANCE_CUSTOM.x;
	float pixel = 2.0 * distance_metres / (abs(PROJECTION_MATRIX[1][1]) * VIEWPORT_SIZE.y);
	float drawn_width = max(width, min_width_pixels * pixel);
	float drawn_length = drawn_width + length(travel) * exposure_seconds * max(seen, min_foreshortening);

	v_size = vec2(drawn_width, drawn_length);
	v_alpha = opacity * INSTANCE_CUSTOM.w * sqrt(width / drawn_width)
		* smoothstep(lens_fade_metres.x, lens_fade_metres.y, distance_metres);
	if (stays_outdoors) {
		v_alpha *= 1.0 - cutaway_indoors(centre, CAMERA_POSITION_WORLD);
	}

	// The particle's own transform is only a position.
	VERTEX = side * VERTEX.x * drawn_width + along * VERTEX.y * drawn_length;
}

void fragment() {
	vec2 at = abs(UV - 0.5) * v_size;
	float radius = v_size.x * 0.5;
	float reach = length(vec2(at.x, max(at.y - (v_size.y * 0.5 - radius), 0.0))) / radius;

	float streaked = 1.0 - v_size.x / v_size.y;
	float taper = mix(1.0, smoothstep(0.0, 0.7, 1.0 - abs(UV.y * 2.0 - 1.0)), streaked);

	ALBEDO = colour * glow;
	ALPHA = v_alpha * smoothstep(1.0, 1.0 - softness, reach) * taper;
}
