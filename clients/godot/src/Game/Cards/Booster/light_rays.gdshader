shader_type canvas_item;
render_mode blend_add;
// Turning beams from one point of the screen, behind the torn pack and behind a rare card.

uniform vec2 centre = vec2(0.5);
uniform vec4 colour : source_color = vec4(1.0, 0.85, 0.5, 1.0);
uniform float strength = 0.0;
// A burst of light around the centre, fading as it falls to 0.
uniform float flash = 0.0;
// A shock wave: 0 at the centre, gone at 1.
uniform float ring = 1.0;

void fragment() {
	vec2 aspect = vec2(SCREEN_PIXEL_SIZE.y / SCREEN_PIXEL_SIZE.x, 1.0);
	vec2 p = (UV - centre) * aspect;
	float away = length(p);
	float angle = atan(p.y, p.x);

	float wide = 0.5 + 0.5 * sin(angle * 7.0 + TIME * 0.35) * sin(angle * 4.0 - TIME * 0.22);
	float fine = 0.5 + 0.5 * sin(angle * 23.0 - TIME * 0.5) * sin(angle * 17.0 + TIME * 0.31);
	float beams = pow(wide, 2.5) * 0.75 + pow(fine, 3.0) * 0.35;
	float light = beams * exp(-away * 2.4) * strength;
	light += exp(-away * 5.0) * strength * 0.45;
	light += exp(-away * mix(9.0, 2.2, flash)) * flash;

	// A lens streak across the flash.
	light += exp(-abs(p.y) * 70.0) * exp(-abs(p.x) * 1.8) * flash * 0.8;

	float radius = sqrt(ring) * 1.05;
	float left = (1.0 - ring) * (1.0 - ring);
	float front = (away - radius) / (0.008 + 0.04 * ring);
	float wake = (away - radius * 0.82) / (0.006 + 0.02 * ring);
	light += (exp(-front * front) * 0.9 + exp(-wake * wake) * 0.35) * left * step(0.0001, ring);

	vec3 lit = mix(colour.rgb, vec3(1.0), clamp(flash * exp(-away * 5.0), 0.0, 0.85));
	COLOR = vec4(lit, clamp(light, 0.0, 1.0));
}
