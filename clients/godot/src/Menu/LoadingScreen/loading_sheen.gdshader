// A soft light that keeps travelling along the bar, so a bar that waits at one figure still looks alive.
// It multiplies the colour under it, so it shows on the fill and stays invisible on the dark ground.

shader_type canvas_item;

uniform float strength : hint_range(0.0, 1.0) = 0.35;
// In pixels: half the width of a light, the way from one light to the next, and how far they move in a second.
uniform float width = 110.0;
uniform float spacing = 900.0;
uniform float speed = 320.0;
uniform float slant = 0.8;
// How much brighter the top edge is than the middle, and how much darker the bottom edge.
uniform float bevel : hint_range(0.0, 1.0) = 0.16;

varying float along;

void vertex() {
	along = VERTEX.x + VERTEX.y * slant;
}

void fragment() {
	float distance_to_light = abs(mod(along - TIME * speed, spacing) - spacing * 0.5);
	float light = 1.0 - smoothstep(0.0, width, distance_to_light);

	COLOR.rgb *= 1.0 + light * strength + (1.0 - 2.0 * UV.y) * bevel;
}
