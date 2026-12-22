// The hole of a rift: rings of torn light stacked into the depth behind a flat quad, darkest at the bottom.
// Cut down from portal.gdshader of Binbun's Godot Portal VFX (CC0) to its opaque, round look.

shader_type spatial;
// Drawn with the transparent things, or the halo in front would fade against it. It writes no depth: smoke beside the
// rift would be cut off along a straight line.
render_mode unshaded, fog_disabled, shadows_disabled, depth_draw_never;

uniform sampler2D noise_texture : repeat_enable;

uniform vec4 rim_colour : source_color = vec4(0.72, 0.9, 1.0, 1.0);
uniform vec4 depth_colour : source_color = vec4(0.74, 0.1, 0.84, 1.0);
uniform float brightness = 1.2;

// 0 is shut, 1 is fully open. Animated by the scene's "open" animation, as the next three are.
uniform float open_amount : hint_range(0.0, 1.0) = 1.0;
// How much narrower the hole is at its bottom.
uniform float shrink_amount : hint_range(0.0, 1.0) = 0.5;
uniform float depth_amount = 1.4;
// How soon the rings darken towards the bottom.
uniform float fade_amount : hint_range(0.0, 16.0) = 1.0;

uniform float density : hint_range(0.0, 1.0) = 0.3;
uniform float shape_warp : hint_range(0.0, 1.0) = 0.3;
uniform int layers : hint_range(1, 64) = 20;

uniform float spin_motion = 0.1;
uniform float inward_motion = 0.2;
uniform float base_motion = 0.2;

vec2 to_polar(vec2 uv) {
	return vec2(atan(uv.x, uv.y) / 2.0, length(uv)) / PI;
}

float blend_overlay(float a, float b) {
	return mix(2.0 * a * b, 1.0 - 2.0 * (1.0 - a) * (1.0 - b), step(0.5, a));
}

// Where the line of sight meets a layer this deep behind the quad.
vec2 parallax(float depth, vec3 normal, vec3 tangent, vec3 view) {
	vec3 n = normalize(normal);
	vec3 t = normalize(tangent);
	vec3 seen = vec3(dot(view, t), dot(view, cross(n, t)), dot(view, n));
	vec2 offset = (seen.xy / max(seen.z, 0.001)) * depth;
	return vec2(-offset.x, offset.y);
}

// 0 in the middle, 1 at the edge of a hole that is open_amount wide and narrows with depth.
float from_middle(vec2 uv, float depth) {
	float distance_out = clamp(length(uv * 2.0 - 1.0), 0.0, 1.0);
	return clamp(distance_out / max(open_amount - depth * shrink_amount, 0.001), 0.0, 1.0);
}

float swirl(vec2 uv, float depth, float scale) {
	vec2 motion = TIME * (depth + base_motion) * vec2(spin_motion, inward_motion);
	vec2 polar = to_polar((uv * 2.0 - 1.0) * scale) + vec2(depth, 0.0) + motion;
	return texture(noise_texture, polar * vec2(scale, 1.0)).r;
}

void vertex() {
	VERTEX += NORMAL * (pow(1.0 - from_middle(UV, 0.0), 0.2) * 2.0 - 1.0) * 0.2 * open_amount;
}

void fragment() {
	if (from_middle(UV, 0.0) > 0.856) {
		discard;
	}

	float light = 0.0;
	for (int i = 0; i < layers; i++) {
		float t = float(i) / float(layers);
		vec2 uv = UV + parallax(t * depth_amount, NORMAL, TANGENT, VIEW);

		float ring = clamp((from_middle(uv, t) - (0.5 - density)) / (1.5 - density), 0.0, 1.0);
		float warp = swirl(uv, t, 2.0) * shape_warp;
		float torn = blend_overlay(ring, swirl(uv * (1.0 - warp), t, 1.0));
		light = max(light, smoothstep(0.79, 0.81, torn) * pow(1.0 - t, fade_amount));
	}

	ALBEDO = mix(depth_colour.rgb, rim_colour.rgb, light) * brightness;
	ALPHA = 1.0;
}
