shader_type canvas_item;
// A sealed foil pack, matching the First Hunt Booster's icon: red, gold bands, the emblem in the middle. It tears
// along a ragged line below its upper crimp; the body and the strip that comes off are drawn by one rect each.
//
// Lengths are in pack widths.

#include "emblem.gdshaderinc"

uniform float pack_height = 1.5;
// How far the tear has come, from the left edge at 0 to the right at 1.
uniform float tear = 0.0;
uniform int part : hint_enum("Sealed", "Body", "Strip") = 0;

uniform vec4 foil_dark : source_color = vec4(0.30, 0.02, 0.05, 1.0);
uniform vec4 foil_light : source_color = vec4(0.86, 0.13, 0.13, 1.0);
uniform vec4 gold : source_color = vec4(0.98, 0.76, 0.32, 1.0);
uniform vec4 light : source_color = vec4(1.0, 0.93, 0.7, 1.0);

const float CRIMP = 0.12;
const float CUT = 0.175;

float stamped(vec2 p) {
	float from_end = min(p.y, pack_height - p.y);
	vec2 middle = p - vec2(0.5, pack_height * 0.46);
	float medallion = length(middle);
	float beads = covered(length(vec2(medallion - 0.335, (fract(atan(middle.y, middle.x) * 5.0929582) - 0.5) * 0.065)), 0.008);
	float bands = max(covered(abs(from_end - CRIMP - 0.012), 0.009), covered(abs(from_end - 0.215), 0.004));
	return max(max(emblem(middle / 0.265), covered(abs(medallion - 0.3), 0.011)), max(bands, beads));
}

void fragment() {
	vec2 p = vec2(UV.x, UV.y * pack_height);
	float from_end = min(p.y, pack_height - p.y);

	float teeth = abs(fract(p.x * 22.0) - 0.5) * 0.045;
	float waist = 0.018 + 0.014 * smoothstep(0.0, 0.35, from_end) * (1.0 - smoothstep(0.35, 0.75, from_end));
	float side = min(p.x, 1.0 - p.x) - waist;
	float inside = covered(-side, 0.0) * covered(teeth + 0.004 - from_end, 0.0);

	// Foil: soft pillow shading, creases that run from the crimps, and a sheen passing over.
	float pillow = sqrt(clamp(side * 5.0, 0.0, 1.0));
	float creases = noise(vec2(p.x * 13.0, p.y * 2.2)) * 0.6 + noise(vec2(p.x * 31.0 + p.y * 4.0, p.y * 3.0)) * 0.4;
	float near_crimp = 1.0 - smoothstep(CRIMP, 0.5, from_end);
	float lit = 0.3 + 0.5 * pillow + (creases - 0.5) * mix(0.25, 0.9, near_crimp) - (p.y / pack_height - 0.4) * 0.3;
	vec3 colour = mix(foil_dark.rgb, foil_light.rgb, clamp(lit, 0.0, 1.0));
	// Creased foil: sharp glints on the folds, and a rainbow that wanders over them.
	float folds = pow(clamp(creases * 1.25, 0.0, 1.0), 7.0);
	colour += vec3(1.0, 0.72, 0.6) * folds * 0.55 * pillow;
	float drift = p.x * 0.8 + p.y * 0.55 + creases * 0.35 - TIME * 0.12;
	float catching = pow(0.5 + 0.5 * sin(drift * 7.0), 3.0);
	colour += rainbow(drift) * catching * 0.20 * pillow;
	// Light along the rounded sides.
	colour += vec3(1.0, 0.45, 0.35) * exp(-side * 42.0) * 0.35;
	float ridge = 0.5 + 0.5 * sin(p.x * 260.0);
	float crimped = covered(from_end, CRIMP);
	colour = mix(colour, mix(foil_dark.rgb, foil_light.rgb, 0.25 + 0.65 * ridge), crimped);

	vec2 middle = p - vec2(0.5, pack_height * 0.46);
	float medallion = length(middle);
	colour = mix(colour, foil_dark.rgb * 0.65, covered(medallion, 0.3) * 0.85);
	const vec2 BEVEL = vec2(0.004, 0.0055);
	float gilded = stamped(p);
	float bevel = stamped(p + BEVEL) - stamped(p - BEVEL);
	float shine = 0.62 + 0.4 * creases + 0.3 * (0.5 - middle.y) + 0.5 * pow(0.5 + 0.5 * sin(drift * 9.0), 6.0);
	colour *= 1.0 - 0.4 * clamp(stamped(p - BEVEL * 1.6) - gilded, 0.0, 1.0);
	colour = mix(colour, gold.rgb * shine + vec3(1.0, 0.85, 0.55) * bevel * 0.45, gilded);
	// The emblem heats up while the pack is torn.
	colour += light.rgb * tear * (gilded * 0.45 + exp(-medallion * 9.0) * 0.6);

	float sheen = p.x + p.y * 0.4 - mix(-0.8, 2.4, fract(TIME * 0.45));
	colour += vec3(1.0, 0.9, 0.8) * exp(-sheen * sheen * 45.0) * 0.4;

	float cut = CUT + (noise(vec2(p.x * 13.0, 3.0)) - 0.5) * 0.03 + (noise(vec2(p.x * 60.0, 9.0)) - 0.5) * 0.012;
	float below = p.y - cut;
	if (part == 0) {
		// Light leaks through the slit, brightest where it is being torn.
		float torn = 1.0 - smoothstep(tear - 0.02, tear, p.x);
		float started = smoothstep(0.0, 0.05, tear);
		float slit = exp(-abs(below) * 70.0) * torn;
		float head = exp(-length(vec2(p.x - tear, below)) * 16.0) * started;
		colour = mix(colour, light.rgb, clamp(slit * 1.4 + head, 0.0, 1.0));
	} else {
		float past_cut = part == 1 ? below : -below;
		inside *= covered(-past_cut, 0.0);
		// The bare foil along the tear.
		colour = mix(colour, vec3(0.93, 0.9, 0.86), covered(past_cut, 0.012));
		if (part == 1) {
			colour += light.rgb * exp(-below * 9.0) * 0.6;
		}
	}

	COLOR = vec4(colour, inside);
}
