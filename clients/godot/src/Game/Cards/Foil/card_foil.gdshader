shader_type canvas_item;
// Holographic foil under the ink of a card. It goes on every part of a card face that is printed on foil; the parts
// share one pattern, because each knows where it lies on the card.
//
// Lengths are in card widths, with 0 in the middle of the card.

#include "res://Game/Cards/Booster/emblem.gdshaderinc"

const int SHEEN = 0;
const int STREAKS = 1;
const int GLITTER = 2;

// Sheen is one smooth rainbow, streaks are upright bars of light on fine lines, glitter is a field of small dots.
uniform int pattern : hint_enum("Sheen", "Streaks", "Glitter") = 0;
uniform float strength : hint_range(0.0, 3.0) = 1.0;
// How much light gets through black ink.
uniform float bare_foil : hint_range(0.0, 1.0) = 0.25;
// How fast the colours run when the card leans.
uniform float hue_speed : hint_range(0.0, 5.0) = 1.4;
// How far the card sways on its own, in radians.
uniform float sway : hint_range(0.0, 0.5) = 0.07;

// Toward the light, in radians.
instance uniform vec2 lean = vec2(0.0);
instance uniform vec2 card_size = vec2(180.0, 252.0);
// The upper left corner of this part on the card, in pixels.
instance uniform vec2 part_offset = vec2(0.0);
instance uniform float shine = 1.0;
// The card's modulate. COLOR already holds it, and the light of the foil has to dim with the ink.
instance uniform vec3 dimmed = vec3(1.0);
// A number of the card's own: it picks the piece of foil the card is cut from, and when the card sways.
instance uniform float cut = 0.0;

varying vec2 on_card;

void vertex() {
	on_card = (VERTEX + part_offset - card_size * 0.5) / card_size.x;
}

// Purer than rainbow(): only one or two channels are lit at a time, as in light split by a grating.
vec3 spectrum(float along) {
	vec3 hues = rainbow(along);
	return hues * hues * (1.4 - 0.4 * hues);
}

vec3 sheen(vec2 p, vec2 light) {
	// Stretched across the bands, so they waver like light on a sheet that is not quite flat.
	float swirl = noise(vec2(p.x + p.y * 0.8, (p.y - p.x * 0.8) * 0.35) * 3.0 + 11.0);
	float along = p.x * 0.62 + p.y * 0.5 + swirl * 0.22;
	vec3 hues = spectrum(along + (light.x + light.y * 0.7) * hue_speed);
	float glare = 0.5 + 0.5 * cos(6.2831853 * (p.x * 0.75 + p.y * 0.42 + swirl * 0.12 - light.x * 1.3 - light.y * 0.9));
	float brushed = 0.9 + 0.2 * noise(vec2(p.x + p.y, (p.y - p.x) * 0.06) * 150.0);
	return (hues * (0.35 + 0.75 * glare) + vec3(0.35) * pow(glare, 8.0)) * brushed;
}

vec3 streaks(vec2 p, vec2 light) {
	const float LINES = 95.0;
	const int BARS = 6;
	float line = floor((p.x + 0.5) * LINES);
	float groove = abs(fract((p.x + 0.5) * LINES) - 0.5) * 2.0;
	// Lines thinner than two pixels would only flicker.
	float seen = smoothstep(0.75, 0.4, fwidth(p.x) * LINES);
	float grain = hash(vec2(line + 64.0, 5.0));

	vec3 total = spectrum(p.x * 0.8 + light.x * hue_speed) * 0.10;
	for (int i = 0; i < BARS; i++) {
		vec2 key = vec2(float(i) + 1.0, 17.0 + cut * 31.0);
		float speed = mix(0.7, 1.9, hash(key));
		float middle = fract((float(i) + hash(key + 7.0)) / float(BARS) + light.x * speed) * 1.6 - 0.8;
		float width = mix(0.025, 0.075, hash(key + 13.0));
		float away = (p.x + p.y * light.y * 0.25 - middle) / width + (grain - 0.5) * 0.7 * seen;
		float bar = exp(-away * away);
		vec3 hues = spectrum(away * 0.22 + hash(key + 19.0) + light.x * hue_speed + p.y * 0.12);
		total += (hues + vec3(0.55) * bar * bar * bar) * bar * mix(0.6, 1.0, hash(key + 23.0));
	}
	return total * mix(1.0, (0.65 + 0.6 * grain) * (1.15 - 0.5 * groove), seen);
}

vec3 dots(vec2 p, vec2 light, float per_width, float salt) {
	vec2 cell = floor(p * per_width + 512.0);
	vec2 inside = fract(p * per_width) - 0.5;
	vec2 key = cell + salt;
	vec2 facet = vec2(hash(key), hash(key + 311.0)) * 2.0 - 1.0;
	float size = mix(0.13, 0.27, hash(key + 401.0));
	vec2 shift = (vec2(hash(key + 97.0), hash(key + 193.0)) - 0.5) * (1.0 - 2.0 * size);
	float dot_shape = covered(length(inside - shift), size);

	// Every dot is a small mirror, and only those that face the light flash.
	vec2 off = facet * 1.25 - light * 4.5 - p * 0.9;
	off -= 2.8 * round(off / 2.8);
	float flash = exp(-dot(off, off) * 2.6);
	vec3 hues = spectrum(facet.x * 0.28 + p.x * 0.35 + p.y * 0.55 + light.x * hue_speed);
	return (hues * 1.3 + vec3(0.5) * flash * flash) * dot_shape * (0.03 + 1.6 * flash);
}

vec3 glitter(vec2 p, vec2 light) {
	vec3 wash = spectrum(p.x * 0.35 + p.y * 0.55 + light.x * hue_speed) * 0.08;
	return wash + dots(p, light, 27.0, 0.0) + dots(p + 0.37, light, 38.0, 1000.0) + dots(p + 0.71, light, 47.0, 2000.0) * 0.8;
}

void fragment() {
	vec2 light = lean + sway * vec2(sin(TIME * 0.8 + cut), cos(TIME * 0.6 + cut * 1.7));
	vec2 on_sheet = on_card + 8.0 * vec2(hash(vec2(cut, 3.0)), hash(vec2(cut, 7.0)));
	vec3 foil;
	if (pattern == STREAKS) {
		foil = streaks(on_card, light);
	} else if (pattern == GLITTER) {
		foil = glitter(on_sheet, light);
	} else {
		foil = sheen(on_sheet, light);
	}
	foil *= strength * shine;

	// Bright ink has no room left to glow. The foil takes some of its white away instead, so it is tinted, not burnt out.
	vec3 ink = COLOR.rgb / max(dimmed, vec3(0.001));
	float bright = dot(ink, vec3(0.3, 0.59, 0.11));
	float lit = 1.0 - exp(-1.5 * max(foil.r, max(foil.g, foil.b)));
	vec3 glow = foil * (ink * (1.0 - 0.75 * bright) + bare_foil * (1.0 - 0.5 * bright));
	COLOR.rgb = min(ink * (1.0 - 0.5 * bright * lit) + glow, vec3(1.0)) * dimmed;
}
