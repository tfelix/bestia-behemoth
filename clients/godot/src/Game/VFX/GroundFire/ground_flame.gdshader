// One flame on a burning square metre, drawn by `GroundFlames` as a multimesh instance.
//
// A volume, so it has a shape from above too: the mesh is only the box around the flame, and each pixel follows its
// line of sight through it. INSTANCE_CUSTOM is (ignited at, out at, seed, height), the times on `GroundFireClock`.

shader_type spatial;

// Premultiplied, so the hot core covers the ground and the thin edge only adds light.
render_mode unshaded, blend_premul_alpha, depth_draw_never, cull_back, shadows_disabled, skip_vertex_transform;

global uniform float ground_fire_clock;
global uniform float ground_fire_burn_seconds;

// The wind the grass sways in, in m/s and Godot's axes. See `grass.gdshader`.
global uniform vec3 weather_wind;

uniform sampler2D depth_texture : hint_depth_texture, repeat_disable, filter_nearest;

group_uniforms colours;
uniform vec3 core_colour : source_color = vec3(1.0, 0.86, 0.5);
uniform vec3 mid_colour : source_color = vec3(1.0, 0.5, 0.1);
uniform vec3 outer_colour : source_color = vec3(0.75, 0.13, 0.02);

group_uniforms shape;
// Half the width of the box, in metres. Over half a cell, so neighbouring flames grow into one front.
uniform float radius : hint_range(0.2, 2.0) = 0.95;

// The width of the flame at its tip, as a share of the width at its foot.
uniform float tip_width : hint_range(0.0, 1.0) = 0.3;

group_uniforms tongues;
// Tiling noise, sampled in world space so a tongue runs on through the neighbouring flames.
uniform sampler3D noise : repeat_enable, filter_linear;

// Metres one tile of the noise covers, across and up.
uniform float tongue_width : hint_range(0.5, 12.0) = 2.4;
uniform float tongue_height : hint_range(0.5, 12.0) = 5.0;
uniform float rise_speed : hint_range(0.0, 8.0) = 2.8;

// How much of the flame the noise eats, at its foot and at its tip.
uniform float erosion_foot : hint_range(0.0, 3.0) = 1.3;
uniform float erosion_tip : hint_range(0.0, 3.0) = 1.9;

group_uniforms density;
// How fast the flame turns opaque, per metre of line of sight.
uniform float density : hint_range(0.0, 20.0) = 7.0;
uniform float opacity : hint_range(0.0, 1.0) = 0.9;
uniform int steps : hint_range(4, 32) = 12;

group_uniforms life;
uniform float rise_seconds : hint_range(0.05, 3.0) = 0.6;

// Has to end before `ClientGroundFire.KeptAfterOutSeconds` drops the record.
uniform float fade_seconds : hint_range(0.05, 3.0) = 1.4;

// What is left of the flame once its ground has burnt down, as a share of its peak. A grass fire is a
// tall front with smouldering ground behind it, not a field of equal flames.
uniform float burnt_down : hint_range(0.0, 1.0) = 0.0;

group_uniforms wind;
// Downwind lean at the tip, in metres per metre of flame, once the wind is strong enough to saturate it.
uniform float wind_max_lean : hint_range(0.0, 2.0) = 1.1;

// The wind speed, in m/s, at which the lean reaches about 63% of `wind_max_lean`.
uniform float wind_reference_speed : hint_range(0.5, 40.0) = 8.0;

// How far the tip licks sideways, as a share of the radius.
const float LICK = 0.8;

// The heat at which the flame shows its core colour.
const float CORE_HEAT = 1.3;

varying flat float v_life;
varying flat vec3 v_base;
// Half the width, the height, and the lean of the tip in metres.
varying flat vec4 v_shape;
varying vec3 v_world;

// Into the space where the flame stands upright, one unit high and one unit in radius.
vec3 to_flame(vec3 world_offset) {
	float y = world_offset.y / v_shape.y;
	return vec3(world_offset.x - v_shape.z * y, world_offset.y, world_offset.z - v_shape.w * y)
		/ vec3(v_shape.x, v_shape.y, v_shape.x);
}

void vertex() {
	float age = ground_fire_clock - INSTANCE_CUSTOM.x;
	float out_at = INSTANCE_CUSTOM.y;
	float seed = INSTANCE_CUSTOM.z;

	float rise = smoothstep(0.0, rise_seconds, age);
	float fade = out_at > 0.0 ? 1.0 - smoothstep(0.0, fade_seconds, ground_fire_clock - out_at) : 1.0;
	float fuel = mix(1.0, burnt_down, smoothstep(0.2, 0.8, age / max(ground_fire_burn_seconds, 0.001)));
	v_life = rise * fade * fuel;

	float flicker = 1.0 + 0.10 * sin(TIME * 9.0 + seed * 40.0) + 0.07 * sin(TIME * 23.0 + seed * 13.0);
	// A flame that is out collapses to a point and costs nothing.
	float alive = step(0.001, v_life);
	float height = INSTANCE_CUSTOM.w * mix(0.3, 1.0, v_life) * flicker * alive;

	float speed = length(weather_wind.xz);
	vec2 downwind = weather_wind.xz / max(speed, 0.001);
	float gust = 1.0 + 0.2 * sin(TIME * 2.7 + seed * 20.0);
	vec2 lean = downwind * wind_max_lean * (1.0 - exp(-speed / max(wind_reference_speed, 0.001))) * gust * height;

	v_shape = vec4(radius * mix(0.6, 1.0, v_life) * alive, height, lean);
	v_base = MODEL_MATRIX[3].xyz;
	float up = VERTEX.y + 0.5;
	v_world = v_base + vec3(VERTEX.x * v_shape.x + lean.x * up, height * up, VERTEX.z * v_shape.x + lean.y * up);

	VERTEX = (VIEW_MATRIX * vec4(v_world, 1.0)).xyz;
}

// Under 0 outside the flame, 1 in its hottest part.
float heat_at(vec3 at, vec3 world) {
	float dying = (1.0 - v_life) * 0.9;
	float width = mix(1.0, tip_width, at.y);

	// Most of the box is empty: where even the hottest noise could not reach, it need not be sampled.
	float reach = max(length(at.xz) - LICK * 0.71 * at.y, 0.0);
	if ((1.0 - reach / width) * 1.5 + 0.55 - at.y * at.y * 0.7 - dying <= 0.0) {
		return 0.0;
	}

	vec3 rising = vec3(world.x, world.y - TIME * rise_speed, world.z) / vec3(tongue_width, tongue_height, tongue_width);
	float broad = texture(noise, rising).r;
	float fine = texture(noise, rising * vec3(2.3, 1.9, 2.3) + vec3(0.37, -TIME * 0.21, 0.71)).r;
	float tongues = smoothstep(0.25, 0.75, broad * 0.6 + fine * 0.4);

	// The upper flame licks sideways; the noise then eats it into tongues.
	vec2 licked = at.xz + (vec2(broad, fine) - 0.5) * 2.0 * LICK * at.y;
	float body = 1.0 - length(licked) / width;

	// A dying flame is eaten away as well, so it thins out into its last tongues.
	return body * 1.5 + 0.55 - at.y * at.y * 0.7 - (1.0 - tongues) * mix(erosion_foot, erosion_tip, at.y)
		- dying;
}

// Where along the ray the box around the upright flame begins (x) and ends (y).
vec2 crossing(vec3 from, vec3 along) {
	vec3 low = (vec3(-1.0, 0.0, -1.0) - from) / along;
	vec3 high = (vec3(1.0, 1.0, 1.0) - from) / along;
	vec3 near = min(low, high);
	vec3 far = max(low, high);
	return vec2(max(near.x, max(near.y, near.z)), min(far.x, min(far.y, far.z)));
}

void fragment() {
	// The ray is measured in distances from the camera to this pixel's point on the box. That point only gives the
	// direction: with MSAA it can lie beside a face seen edge on.
	vec3 ray = v_world - CAMERA_POSITION_WORLD;
	vec3 from = to_flame(CAMERA_POSITION_WORLD - v_base);
	vec3 along = to_flame(v_world - v_base) - from;

	vec4 behind = INV_PROJECTION_MATRIX * vec4(SCREEN_UV * 2.0 - 1.0, texture(depth_texture, SCREEN_UV).r, 1.0);
	float scene = (behind.z / behind.w) / VERTEX.z;
	vec2 inside = crossing(from, along);
	inside.y = min(inside.y, scene);
	if (inside.y <= inside.x) {
		discard;
	}

	float step_length = (inside.y - inside.x) / float(steps);
	float step_metres = step_length * length(ray);

	// Hides the steps without showing a grain of its own.
	float dither = 0.5 + 0.4 * (fract(52.9829189 * fract(dot(FRAGCOORD.xy, vec2(0.06711056, 0.00583715)))) - 0.5);

	float hottest = 0.0;
	float through = 1.0;
	for (int i = 0; i < steps; i++) {
		float t = inside.x + (float(i) + dither) * step_length;
		float heat = heat_at(from + along * t, CAMERA_POSITION_WORLD + ray * t);
		hottest = max(hottest, heat);
		through *= exp(-smoothstep(0.0, 0.3, heat) * density * step_metres);
		if (through < 0.02 && hottest >= CORE_HEAT) {
			break;
		}
	}

	float coverage = 1.0 - through;
	vec3 colour = mix(outer_colour, mid_colour, smoothstep(0.05, 0.45, hottest));
	colour = mix(colour, core_colour, smoothstep(0.6, CORE_HEAT, hottest));

	// The outer flame mostly adds light; only the hotter body hides what is behind it.
	ALBEDO = colour * coverage;
	ALPHA = coverage * opacity * mix(0.3, 1.0, smoothstep(0.1, 0.5, hottest));
}
