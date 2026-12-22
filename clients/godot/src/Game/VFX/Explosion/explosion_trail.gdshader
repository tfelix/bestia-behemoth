// The burning tail behind a thrown chunk, on a `TubeTrailMesh`: hot at the chunk, eaten away towards its end.

shader_type spatial;

render_mode unshaded, cull_disabled, shadows_disabled, particle_trails;

#include "res://Game/VFX/Explosion/explosion_noise.gdshaderinc"

uniform sampler2D heat_ramp : source_color, repeat_disable, filter_linear;
uniform float heat_energy : hint_range(0.0, 8.0) = 1.5;
uniform float noise_scale : hint_range(0.5, 20.0) = 5.0;

varying float v_age;
varying float v_seed;

void vertex() {
	v_age = clamp(INSTANCE_CUSTOM.y / max(INSTANCE_CUSTOM.w, 0.001), 0.0, 1.0);
	v_seed = COLOR.r;
}

void fragment() {
	float tail = UV.y;
	float around = abs(UV.x * 2.0 - 1.0);
	float noise = explosion_fbm(vec3(around * 1.5, tail * noise_scale + v_age * 9.0, v_seed * 40.0));

	float left = 1.15 - tail * 0.7 - v_age * 1.1;
	if (noise > left) {
		discard;
	}
	float heat = 1.0 - tail * 0.8 - v_age * 0.5 + (noise - 0.5) * 0.8;
	vec4 fire = texture(heat_ramp, vec2(clamp(heat, 0.0, 1.0), 0.5));
	ALBEDO = fire.rgb * heat_energy;
}
