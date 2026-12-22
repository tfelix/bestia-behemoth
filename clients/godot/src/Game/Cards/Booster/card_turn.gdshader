shader_type canvas_item;
// One card turning in space, seen in perspective: its painted back, and its face from a texture. The rect is larger
// than the card, so a corner that swings toward the viewer is not cut off.
//
// Lengths are in card widths.

#include "emblem.gdshaderinc"

uniform sampler2D face : filter_linear, repeat_disable;
// The size of the card as a share of the rect.
uniform vec2 card_share = vec2(0.5);
uniform float card_height = 1.4;
// Radians: 0 shows the face, PI the back.
uniform float turn = 3.14159265;
// Off while a card spins several times, so the face stays hidden until the last half turn.
uniform bool face_shown = false;
uniform vec2 tilt = vec2(0.0);
// Leaves only the shadow, under a card face drawn by other means.
uniform bool shadow_only = false;
// A glowing card casts none.
uniform float shadow_strength = 0.6;

uniform vec4 back_dark : source_color = vec4(0.10, 0.07, 0.17, 1.0);
uniform vec4 back_light : source_color = vec4(0.27, 0.19, 0.42, 1.0);
uniform vec4 gold : source_color = vec4(0.86, 0.66, 0.30, 1.0);
uniform vec4 gem : source_color = vec4(0.55, 0.35, 1.0, 1.0);
uniform float gem_light = 0.5;

const float EYE_DISTANCE = 2.6;
const float CORNER = 0.055;

// Coverage of everything stamped in gold on the back.
float gilding(vec2 p) {
	vec2 half_size = vec2(0.5, card_height * 0.5);
	float edge = rounded_box(p, half_size, CORNER);
	float rim = covered(abs(edge + 0.018), 0.018);
	float inner = covered(abs(edge + 0.075), 0.006);
	float medallion = length(p);
	float rings = max(covered(abs(medallion - 0.33), 0.009), covered(abs(medallion - 0.365), 0.004));
	float beads = covered(length(vec2(medallion - 0.395, (fract(atan(p.y, p.x) * 3.8197186) - 0.5) * 0.1)), 0.009);
	vec2 corner = abs(p) - half_size + 0.15;
	float corner_star = four_points(corner, 0.085, 0.6);
	float corner_arc = covered(abs(length(corner - 0.075) - 0.2), 0.005) * step(edge, -0.075);
	// Slender points above and below the medallion.
	float spire = four_points(vec2(p.x, abs(p.y) - 0.49), 0.075, 0.5);
	return max(max(max(rim, inner), max(rings, beads)), max(max(emblem(p / 0.29), spire), max(corner_star, corner_arc)));
}

vec3 card_back(vec2 p) {
	vec2 half_size = vec2(0.5, card_height * 0.5);
	float from_middle = length(p / half_size);
	vec3 colour = mix(back_light.rgb, back_dark.rgb, smoothstep(0.1, 1.25, from_middle));

	// A lattice of fine diamonds, brighter where they cross.
	vec2 lattice = abs(fract(vec2(p.x + p.y, p.x - p.y) * 7.0) - 0.5);
	float line = 1.0 - smoothstep(0.0, 0.06, min(lattice.x, lattice.y));
	colour += back_light.rgb * line * 0.45;
	// Foil in the lattice that catches the light as the card sways.
	float glance = p.x * 0.9 + p.y * 0.5 + tilt.x * 2.5 - tilt.y * 2.0;
	float catching = pow(0.5 + 0.5 * sin(glance * 5.0 + TIME * 0.9), 3.0);
	colour += rainbow(glance + TIME * 0.05) * (line * 0.55 + 0.07) * catching;

	float medallion = length(p);
	float pulse = 0.8 + 0.2 * sin(TIME * 2.1);
	colour = mix(colour, back_dark.rgb * 0.6 + gem.rgb * gem_light * 0.35 * pulse * (1.0 - medallion * 2.6), covered(medallion, 0.33));

	// Lit from the upper left: the difference across an edge is its bevel.
	const vec2 BEVEL = vec2(0.0045, 0.006);
	float gilded = gilding(p);
	float bevel = gilding(p + BEVEL) - gilding(p - BEVEL);
	float polish = 0.72 + 0.3 * noise(p * 7.0) + 0.55 * pow(0.5 + 0.5 * sin(glance * 7.0 - 0.6), 6.0) - p.y * 0.2;
	colour *= 1.0 - 0.45 * clamp(gilding(p - BEVEL * 1.6) - gilded, 0.0, 1.0);
	colour = mix(colour, gold.rgb * polish + vec3(1.0, 0.85, 0.55) * bevel * 0.45, gilded);

	float eye = length(p) / 0.029;
	colour = mix(colour, gem.rgb * (0.5 + gem_light) * (1.25 - 0.5 * eye), covered(eye, 1.0));
	return colour + gem.rgb * exp(-medallion * 11.0) * gem_light * pulse;
}

void fragment() {
	float cos_y = cos(turn + tilt.x);
	float sin_y = sin(turn + tilt.x);
	float cos_x = cos(tilt.y);
	float sin_x = sin(tilt.y);
	mat3 about_y = mat3(vec3(cos_y, 0.0, -sin_y), vec3(0.0, 1.0, 0.0), vec3(sin_y, 0.0, cos_y));
	mat3 about_x = mat3(vec3(1.0, 0.0, 0.0), vec3(0.0, cos_x, sin_x), vec3(0.0, -sin_x, cos_x));
	mat3 pose = about_x * about_y;

	// Where the ray through this pixel meets the plane of the card.
	vec2 on_screen = (UV - 0.5) / card_share * vec2(1.0, card_height);
	vec3 ray = vec3(on_screen, EYE_DISTANCE);
	vec3 normal = pose[2];
	float facing = dot(normal, ray);
	float along = normal.z * EYE_DISTANCE / (abs(facing) < 0.0001 ? 0.0001 : facing);
	vec3 hit = vec3(0.0, 0.0, -EYE_DISTANCE) + along * ray;
	vec2 p = (transpose(pose) * hit).xy;

	bool front = facing > 0.0;
	if (!front) {
		p.x = -p.x;
	}
	vec2 half_size = vec2(0.5, card_height * 0.5);
	float inside = covered(rounded_box(p, half_size, CORNER), 0.0) * step(0.0, along);

	vec4 colour = vec4(card_back(p), 1.0);
	if (front && face_shown) {
		colour = texture(face, p / vec2(1.0, card_height) + 0.5);
	}

	// Dark when edge-on, with a streak of light sweeping across as the card swings.
	float swing = 1.0 - abs(normal.z);
	colour.rgb *= mix(1.0, 0.4, swing);
	float streak = (p.x + p.y * 0.35) * 2.2 + (abs(normal.z) - 0.6) * 3.0;
	colour.rgb += vec3(1.0, 0.95, 0.85) * exp(-streak * streak * 6.0) * smoothstep(0.02, 0.5, swing) * 0.7;

	float shown = shadow_only ? 0.0 : colour.a * inside;
	vec2 cast_size = half_size * vec2(max(abs(normal.z), 0.06), 1.0);
	float shadow = shadow_strength * (1.0 - smoothstep(-0.05, 0.09, rounded_box(on_screen - vec2(0.025, 0.045), cast_size, CORNER)));
	float alpha = shown + shadow * (1.0 - shown);
	COLOR = vec4(colour.rgb * shown / max(alpha, 0.0001), alpha);
}
