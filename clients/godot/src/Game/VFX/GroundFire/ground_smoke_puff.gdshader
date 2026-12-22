// One puff of the smoke over burning ground: a billboard torn up by noise and lit like a ball, so it has a shape from
// above and the fire glows through it from below. INSTANCE_CUSTOM is the CUSTOM of `ground_smoke.gdshader`.

shader_type spatial;

render_mode blend_mix, depth_draw_never, cull_disabled, shadows_disabled, specular_disabled;

uniform sampler2D depth_texture : hint_depth_texture, repeat_disable, filter_nearest;
uniform sampler3D noise : repeat_enable, filter_linear;

// How much of the noise one puff spans, and how far it rolls over the puff's life.
uniform float wisp_scale : hint_range(0.05, 2.0) = 0.42;
uniform float churn : hint_range(0.0, 2.0) = 0.35;
uniform float raggedness : hint_range(0.0, 2.0) = 1.3;

// The share of the light on the far side that comes through.
uniform float translucency : hint_range(0.0, 1.0) = 0.3;

// Metres over which a puff fades where it meets the ground.
uniform float ground_fade : hint_range(0.01, 3.0) = 0.6;

varying flat float v_age;
varying flat float v_seed;

void vertex() {
	v_age = INSTANCE_CUSTOM.y;
	v_seed = INSTANCE_CUSTOM.z;

	float size = length(MODEL_MATRIX[0].xyz);
	MODELVIEW_MATRIX = VIEW_MATRIX * mat4(
		INV_VIEW_MATRIX[0] * size, INV_VIEW_MATRIX[1] * size, INV_VIEW_MATRIX[2] * size, MODEL_MATRIX[3]);
	MODELVIEW_NORMAL_MATRIX = mat3(MODELVIEW_MATRIX);
}

void fragment() {
	vec2 disc = vec2(UV.x * 2.0 - 1.0, 1.0 - UV.y * 2.0);
	float from_centre = length(disc);

	// Every lamp nearby is worked out for each pixel that is kept, and a good part of a puff is see-through.
	if (from_centre >= 1.0) {
		discard;
	}

	float turn = v_seed * TAU;
	vec2 spun = mat2(vec2(cos(turn), sin(turn)), vec2(-sin(turn), cos(turn))) * disc;
	vec3 at = vec3(spun * wisp_scale, v_seed * 13.0 + v_age * churn);
	float wisps = texture(noise, at).r * 0.65 + texture(noise, at * 2.3 + 0.37).r * 0.35;

	float body = 1.0 - from_centre - (1.0 - smoothstep(0.25, 0.75, wisps)) * raggedness * mix(0.35, 0.7, v_age);
	if (body <= 0.0) {
		discard;
	}

	vec4 behind = INV_PROJECTION_MATRIX * vec4(SCREEN_UV * 2.0 - 1.0, texture(depth_texture, SCREEN_UV).r, 1.0);
	float gap = VERTEX.z - behind.z / behind.w;

	NORMAL = normalize(vec3(disc, sqrt(max(1.0 - from_centre * from_centre, 0.0)) + 0.2));
	ALBEDO = COLOR.rgb * mix(0.7, 1.15, wisps);
	BACKLIGHT = vec3(translucency);
	ROUGHNESS = 1.0;
	ALPHA = COLOR.a * smoothstep(0.0, 0.45, body) * clamp(gap / ground_fade, 0.0, 1.0);
}
