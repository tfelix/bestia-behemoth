// Mist, blown snow and sand lying on the land and drifting with the wind, drawn over the finished ground in one
// pass over the screen. The thickness is that of air thinning with height above the ground around the player, so
// it fills the low places and treetops stand out of it.
shader_type spatial;
render_mode unshaded, cull_disabled, depth_draw_never, depth_test_disabled, shadows_disabled, fog_disabled;

uniform sampler2D depth_texture : hint_depth_texture, repeat_disable, filter_nearest;
uniform sampler2D billows : repeat_enable, filter_linear_mipmap;

global uniform vec2 weather_gust_drift;
global uniform vec3 weather_wind;

uniform vec3 colour : source_color = vec3(0.7);
// How thick the air is, 0 none to 1.
uniform float density = 0.0;
// What the player stands on, and how far they are from the camera.
uniform vec3 focus;

// Metres over which the air thins to a third.
uniform float height_metres = 3.5;
// Optical depth of a metre of the thickest air at the ground.
uniform float thickness_per_metre = 0.16;
// Metres across one repeat of the billows.
uniform float billow_metres = 105.0;
// How far apart the thin and the thick places are, 0 even to 1.
uniform float contrast : hint_range(0.0, 1.0) = 0.6;
// Never more than this hides, and less around the player, who has to stay visible.
uniform float most_opaque : hint_range(0.0, 1.0) = 0.75;
uniform float share_at_player : hint_range(0.0, 1.0) = 0.45;
uniform vec2 clearing_metres = vec2(3.0, 14.0);

void vertex() {
	POSITION = vec4(VERTEX.xy, 1.0, 1.0);
}

// Billows smeared along the wind: round in still air, long sheets in a storm. Smeared by adding samples rather
// than by stretching the coordinates, which would swing the whole pattern around the world's origin as the wind
// turns.
float billow(vec2 at, vec2 smear) {
	float sum = 0.0;
	for (int i = 0; i < 4; i++) {
		sum += textureLod(billows, (at + smear * (float(i) - 1.5)) / billow_metres, 0.0).r;
	}
	return sum * 0.25;
}

void fragment() {
	float raw = textureLod(depth_texture, SCREEN_UV, 0.0).r;
	vec4 view = INV_PROJECTION_MATRIX * vec4(SCREEN_UV * 2.0 - 1.0, raw, 1.0);
	vec3 surface = (INV_VIEW_MATRIX * vec4(view.xyz / view.w, 1.0)).xyz;

	vec3 path = surface - CAMERA_POSITION_WORLD;
	float far = length(path);
	vec3 ray = path / far;
	far = min(far, 150.0);
	surface = CAMERA_POSITION_WORLD + ray * far;

	// Air of thickness exp(-height / height_metres) added up along the line of sight.
	float low = max(surface.y - focus.y, -height_metres);
	float high = max(CAMERA_POSITION_WORLD.y - focus.y, -height_metres);
	float rise = high - low;
	float air = abs(rise) < 0.05
		? exp(-low / height_metres) * far
		: height_metres * (exp(-low / height_metres) - exp(-high / height_metres)) * far / rise;

	// Two layers at different heights, so they slide over each other when the camera moves.
	vec2 smear = weather_wind.xz * 0.28;
	vec3 upper = surface - ray * min(height_metres / max(-ray.y, 0.2), far * 0.5);
	float thick = billow(surface.xz - weather_gust_drift * 0.55, smear) * 0.55
		+ billow(upper.xz * 1.7 - weather_gust_drift * 0.9 + 31.0, smear * 1.7) * 0.45;
	// Even where there is no ground behind it: against the sky the billows would be drawn out into rays.
	thick = mix(1.0, 2.0 * smoothstep(0.28, 0.72, thick), raw > 0.0 ? contrast : 0.0);

	float near_player = smoothstep(clearing_metres.x, clearing_metres.y, length(surface.xz - focus.xz));
	float seen = density * thickness_per_metre * air * thick * mix(share_at_player, 1.0, near_player);

	ALBEDO = colour;
	ALPHA = most_opaque * (1.0 - exp(-seen));
}
