// The footprint of a skill's area. Drawn on a box, but painted onto whatever ground lies inside the box, so it follows
// slopes. A decal would do the same, but cannot move or take its colours from a palette.

group_uniforms Color;
uniform vec3 primary_color : source_color = vec3(1.0);
uniform vec3 secondary_color : source_color = vec3(0.6);
uniform vec3 tertiary_color : source_color = vec3(0.2);
uniform float emission = 1.0;

group_uniforms Shape;
uniform sampler2D noise_texture : repeat_enable, filter_linear_mipmap;
uniform float ring : hint_range(0.0, 1.0) = 0.8;
// How far the ring's glow reaches inwards, in metres.
uniform float ring_reach : hint_range(0.0, 3.0) = 0.6;
// How opaque the whole square is.
uniform float fill : hint_range(0.0, 1.0) = 0.2;
// Takes the square from the light colour of the palette to its darkest.
uniform float darkness : hint_range(0.0, 1.0) = 0.0;
// How much the noise breaks up the square and the ring.
uniform float raggedness : hint_range(0.0, 1.0) = 0.4;
// How fast that noise moves.
uniform float unrest : hint_range(0.0, 2.0) = 0.15;

group_uniforms Picture;
// Laid over the whole square; only its alpha counts.
uniform sampler2D picture : hint_default_transparent, repeat_disable, filter_linear_mipmap;
uniform float picture_strength : hint_range(0.0, 1.0) = 0.6;
// Takes the picture from the light colour of the palette to nearly black, for what is torn into the ground.
uniform float picture_darkness : hint_range(0.0, 1.0) = 0.0;
// In radians per second.
uniform float picture_turn : hint_range(-2.0, 2.0) = 0.0;
uniform float pulse_depth : hint_range(0.0, 1.0) = 0.15;
uniform float pulse_speed : hint_range(0.0, 20.0) = 1.5;

group_uniforms Animation;
// The whole mark spreads from the middle until this is 1.
uniform float grow_amount : hint_range(0.0, 1.0) = 1.0;
uniform float fade_amount : hint_range(0.0, 1.0) = 1.0;

// How far the ground rises per metre along x and z.
uniform vec2 slope = vec2(0.0);

uniform sampler2D depth_texture : hint_depth_texture, repeat_disable, filter_nearest;

const float LINE_METRES = 0.045;
// Taller than the grass, lower than a body.
const float GRASS_METRES = 0.6;
// What rises further above the slope is taken for a body.
const float HUMP_METRES = 1.3;

varying flat vec3 middle;
varying flat float half_width;

void vertex() {
	middle = MODEL_MATRIX[3].xyz;
	half_width = length(MODEL_MATRIX[0].xyz);
}

float noise_at(vec2 uv) {
	return texture(noise_texture, uv).r;
}

float height_over_slope(vec3 v) {
	return v.y - dot(slope, v.xz);
}

vec4 laid_over(vec4 below, vec4 above) {
	float alpha = above.a + below.a * (1.0 - above.a);
	return vec4(mix(below.rgb, above.rgb, above.a / max(alpha, 0.001)), alpha);
}

void fragment() {
	float depth = textureLod(depth_texture, SCREEN_UV, 0.0).r;
	vec4 seen = INV_PROJECTION_MATRIX * vec4(SCREEN_UV * 2.0 - 1.0, depth, 1.0);
	vec3 from_middle = (INV_VIEW_MATRIX * vec4(seen.xyz / seen.w, 1.0)).xyz - middle;

	float rise = height_over_slope(from_middle);
	float reach_up = half_width * 0.5;
	float within = 1.0 - smoothstep(0.7, 1.0, abs(rise) / (rise > 0.0 ? min(reach_up, HUMP_METRES) : reach_up));
#ifdef ON_GRASS
	// Blades would tear the lines into streaks, so the mark is drawn where the ground behind them should be.
	vec3 sight = normalize(from_middle - (CAMERA_POSITION_WORLD - middle));
	float over_ground = clamp(rise, 0.0, GRASS_METRES);
	from_middle += sight * over_ground / max(-height_over_slope(sight), 0.1);
#else
	// Off the ground only what faces up is painted: a slope is, a body standing there is not.
	vec3 normal = normalize(cross(dFdy(from_middle), dFdx(from_middle)));
	within *= mix(1.0, smoothstep(0.5, 0.75, abs(normal.y)), smoothstep(0.03, 0.18, abs(rise)));
#endif

	vec2 at = from_middle.xz / max(grow_amount, 0.001);
	float to_edge = half_width - max(abs(at.x), abs(at.y));
	float to_ring = half_width - LINE_METRES - length(at);

	float drift = TIME * unrest;
	float clouds = noise_at(at * 0.13 + vec2(drift, 0.0) * 0.3) * noise_at(at * 0.21 - vec2(0.0, drift) * 0.3) * 2.2;
	float tongues = noise_at(vec2(atan(at.y, at.x) / TAU * 3.0, length(at) * 0.15 + drift * 0.5));

	float square = smoothstep(0.0, 0.12, to_edge);
	float square_glow = fill * square * mix(1.0, clouds, raggedness);
	// A little stronger along the border, so the corners outside the ring still read as struck.
	square_glow += fill * (1.0 - fill) * 0.6 * square * (1.0 - smoothstep(0.0, 0.35, to_edge));

	float line = 1.0 - smoothstep(LINE_METRES * 0.4, LINE_METRES * 1.3, abs(to_ring));
	float reach = max(ring_reach * mix(1.0, tongues * 2.0, raggedness), 0.01);
	float inner_glow = to_ring > 0.0 ? pow(max(1.0 - to_ring / reach, 0.0), 2.0) * 0.6 : 0.0;
	float ring_glow = ring * max(line, inner_glow);

	float pulse = 1.0 + sin(TIME * pulse_speed) * pulse_depth;
	float angle = TIME * picture_turn;
	vec2 turned = mat2(vec2(cos(angle), sin(angle)), vec2(-sin(angle), cos(angle))) * at;
	float drawn = texture(picture, turned / half_width * 0.5 + 0.5).a * picture_strength * pulse * square;

	vec4 painted = vec4(mix(secondary_color, tertiary_color, darkness), clamp(square_glow, 0.0, 1.0));
	vec3 picture_color = mix(mix(secondary_color, primary_color, drawn), tertiary_color * 0.25, picture_darkness);
	painted = laid_over(painted, vec4(picture_color, clamp(drawn, 0.0, 1.0)));
	// A dark rim keeps the ring readable on snow and sand.
	float rim = 0.4 * ring * (1.0 - smoothstep(LINE_METRES, LINE_METRES * 3.5, abs(to_ring)));
	painted = laid_over(painted, vec4(tertiary_color * 0.5, rim));
	painted = laid_over(painted, vec4(mix(secondary_color, primary_color, 0.7 * ring_glow * ring_glow), ring_glow));

	ALBEDO = painted.rgb * emission;
	ALPHA = painted.a * within * fade_amount;
}
