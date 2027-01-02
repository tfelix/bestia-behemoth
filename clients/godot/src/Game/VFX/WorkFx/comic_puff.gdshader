// One ball of a comic smoke cloud: two flat tones and a soft outline. A few large round bites eat it away at the end,
// and where they meet, crescents and rings are left over.
//
// Expects a `ParticleProcessMaterial` whose colour's red channel is a random seed per particle.

shader_type spatial;

// Without the far wall, or a hole would show the inside of a hollow ball.
render_mode cull_back, specular_disabled, shadows_disabled;

#include "res://Game/VFX/Explosion/explosion_noise.gdshaderinc"

instance uniform vec3 tint : source_color = vec3(1.0);

group_uniforms tones;
uniform vec3 lit_colour : source_color = vec3(0.86, 0.86, 0.87);
uniform vec3 shade_colour : source_color = vec3(0.72, 0.73, 0.76);
uniform vec3 rim_colour : source_color = vec3(0.5, 0.51, 0.55);
// How much of the ball's upper side is lit.
uniform float lit_share : hint_range(-1.0, 1.0) = 0.25;
uniform float rim_width : hint_range(0.0, 1.0) = 0.22;
// Light of its own, so that a cloud stays pale on its side turned away from the sun.
uniform float glow : hint_range(0.0, 1.0) = 0.3;

group_uniforms shape;
uniform float lobe_scale : hint_range(0.2, 6.0) = 1.5;
uniform float lobe_depth : hint_range(0.0, 1.0) = 0.24;

group_uniforms dissolve;
uniform float dissolve_from : hint_range(0.0, 1.0) = 0.35;
// How far apart the bites start, as a share of the time the ball takes to go.
uniform float bite_stagger : hint_range(0.0, 0.9) = 0.45;

const int BITES = 4;
// Far enough for the bites to cover the whole ball between them.
const float BITE_REACH = 1.75;

varying float v_age;
varying float v_seed;
varying vec3 v_direction;
varying float v_lobe;

vec3 bite_direction(int index, float seed) {
	// Spread evenly over the ball, then turned by the seed so that no two balls break alike.
	float height = 1.0 - (float(index) + 0.5) * 2.0 / float(BITES);
	float around = float(index) * 2.39996 + seed * 47.0;
	vec3 spot = vec3(sqrt(1.0 - height * height) * vec2(cos(around), sin(around)), height);
	float tilt = seed * 29.0;
	return vec3(spot.x, spot.y * cos(tilt) - spot.z * sin(tilt), spot.y * sin(tilt) + spot.z * cos(tilt));
}

bool is_bitten(vec3 direction, float seed, float gone) {
	for (int i = 0; i < BITES; i++) {
		float start = fract(seed * 13.0 + float(i) * 0.618) * bite_stagger;
		float radius = BITE_REACH * clamp((gone - start) / (1.0 - start), 0.0, 1.0);
		if (distance(direction, bite_direction(i, seed)) < radius) {
			return true;
		}
	}
	return false;
}

void vertex() {
	v_age = clamp(INSTANCE_CUSTOM.y / max(INSTANCE_CUSTOM.w, 0.001), 0.0, 1.0);
	v_seed = COLOR.r;
	v_direction = normalize(VERTEX);
	v_lobe = explosion_billow(v_direction * lobe_scale + vec3(v_seed * 31.0, v_seed * 17.0 - v_age * 0.5, v_seed * 23.0));
	VERTEX *= 1.0 - lobe_depth + lobe_depth * v_lobe;
}

void fragment() {
	vec3 direction = normalize(v_direction);
	if (is_bitten(direction, v_seed, clamp((v_age - dissolve_from) / (1.0 - dissolve_from), 0.0, 1.0))) {
		discard;
	}

	vec3 up = (VIEW_MATRIX * vec4(0.0, 1.0, 0.0, 0.0)).xyz;
	// The round ball's own shade, bent a little by its lobes: their own shade would break the two tones up.
	vec3 ball = normalize((VIEW_MATRIX * vec4(direction, 0.0)).xyz);
	float lit = dot(ball, normalize(up + vec3(-0.35, 0.0, 0.45))) + (v_lobe - 0.5) * 0.9;
	float facing = clamp(dot(NORMAL, VIEW), 0.0, 1.0);

	vec3 colour = mix(shade_colour, lit_colour, smoothstep(0.0, 0.05, lit - lit_share));
	colour = mix(rim_colour, colour, smoothstep(rim_width, rim_width + 0.05, facing)) * tint;

	ALBEDO = colour * (1.0 - glow);
	EMISSION = colour * glow * 0.6;
	ROUGHNESS = 1.0;
}

void light() {
	// The two tones are the colour's; the light only says how bright the day is.
	DIFFUSE_LIGHT += 0.8 * mix(0.5, 1.0, ATTENUATION) * LIGHT_COLOR / PI;
}
