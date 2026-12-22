// One billowing ball of an explosion: fire that cools into smoke, which then curls away. Also draws the dust
// and the thrown chunks, which are the same ball with less heat.
//
// Expects a `ParticleProcessMaterial` whose colour's red channel is a random seed per particle.

shader_type spatial;

render_mode cull_back, specular_disabled, shadows_disabled;

#include "res://Game/VFX/Explosion/explosion_noise.gdshaderinc"

group_uniforms shape;
uniform float lobe_scale : hint_range(0.2, 6.0) = 1.5;
uniform float lobe_depth : hint_range(0.0, 1.0) = 0.45;
// How far the lobes roll through the ball over its life.
uniform float churn : hint_range(0.0, 4.0) = 0.9;

group_uniforms heat;
// Smoke on the left to white heat on the right. Alpha is how much of the smoke the fire hides.
uniform sampler2D heat_ramp : source_color, repeat_disable, filter_linear;
uniform float heat_energy : hint_range(0.0, 8.0) = 1.5;
uniform float heat_at_start : hint_range(-1.0, 3.0) = 1.5;
uniform float heat_at_end : hint_range(-3.0, 1.0) = -1.2;
// The share of the life after which the ball has cooled to `heat_at_end`.
uniform float burn_share : hint_range(0.01, 1.0) = 0.6;
uniform float heat_noise_scale : hint_range(0.2, 10.0) = 2.2;
uniform float heat_noise_strength : hint_range(0.0, 3.0) = 1.1;
// Positive heats what faces the camera, negative heats the silhouette.
uniform float facing_heat : hint_range(-1.0, 1.0) = 0.25;
uniform float crease_heat : hint_range(0.0, 2.0) = 0.35;

group_uniforms smoke;
uniform vec3 smoke_dark : source_color = vec3(0.13, 0.11, 0.12);
uniform vec3 smoke_light : source_color = vec3(0.26, 0.23, 0.24);
// The fire shining through young smoke. Gone once the ball has cooled.
uniform vec3 smoke_glow : source_color = vec3(0.85, 0.16, 0.03);
// How much light falls through to the side turned away from it.
uniform float translucency : hint_range(0.0, 1.0) = 0.0;

group_uniforms dissolve;
uniform float dissolve_from : hint_range(0.0, 1.0) = 0.5;
uniform float swirl_scale : hint_range(0.5, 12.0) = 3.0;
uniform float swirl_twist : hint_range(0.0, 12.0) = 4.0;

varying float v_age;
varying float v_seed;
varying float v_bump;
varying vec3 v_direction;
// Where on the ball's disc, as the camera sees it, -1 to 1.
varying vec2 v_disc;

float lobes(vec3 direction, float seed, float age) {
	return explosion_billow(direction * lobe_scale + vec3(seed * 31.0, seed * 17.0 - age * churn, seed * 23.0));
}

vec3 swollen(vec3 direction, float seed, float age) {
	return direction * (1.0 - lobe_depth + lobe_depth * lobes(direction, seed, age));
}

void vertex() {
	v_age = clamp(INSTANCE_CUSTOM.y / max(INSTANCE_CUSTOM.w, 0.001), 0.0, 1.0);
	v_seed = COLOR.r;

	float radius = length(VERTEX);
	vec3 direction = VERTEX / max(radius, 0.0001);
	v_direction = direction;
	v_bump = lobes(direction, v_seed, v_age);

	vec3 side = normalize(cross(direction, abs(direction.y) < 0.9 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0)));
	vec3 other_side = cross(direction, side);
	const float STEP = 0.06;
	vec3 here = swollen(direction, v_seed, v_age);
	vec3 along_side = swollen(normalize(direction + side * STEP), v_seed, v_age) - here;
	vec3 along_other = swollen(normalize(direction + other_side * STEP), v_seed, v_age) - here;
	vec3 normal = normalize(cross(along_side, along_other));
	NORMAL = dot(normal, direction) < 0.0 ? -normal : normal;

	VERTEX = here * radius;
	v_disc = (mat3(MODELVIEW_MATRIX) * direction).xy / length(MODELVIEW_MATRIX[0].xyz);
}

float swirl(vec2 disc) {
	float turn = v_seed * TAU + v_age * 1.5 + swirl_twist * (1.0 - length(disc));
	vec2 spun = mat2(vec2(cos(turn), sin(turn)), vec2(-sin(turn), cos(turn))) * disc;
	return explosion_fbm(vec3(spun * swirl_scale, v_seed * 41.0 + v_age));
}

void fragment() {
	float curl = swirl(v_disc);

	float gone = smoothstep(dissolve_from, 1.0, v_age);
	float holds_until = mix(curl, 1.0 - dot(v_disc, v_disc), 0.3);
	if (gone > 0.0 && holds_until < gone * 0.85) {
		discard;
	}

	float facing = clamp(dot(NORMAL, VIEW), 0.0, 1.0);
	float noise = explosion_fbm(v_direction * heat_noise_scale + vec3(v_seed * 53.0, -v_age * 2.0, v_seed * 29.0));
	float cooled = clamp(v_age / burn_share, 0.0, 1.0);
	float heat = mix(heat_at_start, heat_at_end, cooled)
		+ (noise - 0.5) * 2.0 * heat_noise_strength
		+ (facing - 0.5) * 2.0 * facing_heat
		+ (1.0 - v_bump) * crease_heat;

	vec4 fire = texture(heat_ramp, vec2(clamp(heat, 0.0, 1.0), 0.5));
	float strand = smoothstep(0.42, 0.56, curl);
	vec3 smoke = mix(smoke_dark, smoke_light, strand);
	vec3 glow = smoke_glow * mix(0.4, 1.0, strand) * (1.0 - cooled) * (1.0 - cooled);

	ALBEDO = smoke * (1.0 - fire.a);
	EMISSION = mix(glow, fire.rgb * heat_energy, fire.a);
	ROUGHNESS = 1.0;
}

void light() {
	// Two flat tones instead of a falloff.
	float towards = dot(NORMAL, LIGHT);
	float tone = 0.55 * smoothstep(-0.05, 0.08, towards) + 0.45 * smoothstep(0.45, 0.58, towards);
	DIFFUSE_LIGHT += mix(tone, 1.0, translucency) * ATTENUATION * LIGHT_COLOR / PI;
}
