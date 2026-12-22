// Breaks the loading picture up into shapes that shrink until the world behind it is all that is left.
// One gradient says where it starts, the shape texture says what the pieces look like.
// After the transition shader of Binbun's Modular Transitions (CC0).

shader_type canvas_item;

// 0 is the whole picture, 1 is nothing of it.
uniform float progress : hint_range(0.0, 1.0) = 0.0;

// Dark goes first.
uniform sampler2D order_texture;
// Dark parts of a piece go first.
uniform sampler2D shape_texture : repeat_enable;
uniform float pieces_across = 32.0;
// How much of the screen is breaking up at once.
uniform float width : hint_range(0.01, 1.0) = 0.4;

// Glow along the edge of what is left. Its alpha is its strength.
uniform vec4 rim : source_color = vec4(0.0);
uniform float rim_width : hint_range(0.0, 0.5) = 0.045;

void fragment() {
	vec2 across = vec2(1.0, SCREEN_PIXEL_SIZE.x / SCREEN_PIXEL_SIZE.y);
	float shape = texture(shape_texture, SCREEN_UV * across * pieces_across).r;
	float gone = clamp((progress * (1.0 + width) - texture(order_texture, SCREEN_UV).r) / width, 0.0, 1.0);

	// Stretched past both ends, so the soft edge leaves no hole at the start and no speck at the end.
	float soft = clamp(fwidth(shape), 0.001, 0.1);
	float edge = mix(-soft, 1.0 + soft, gone);
	float kept = smoothstep(edge - soft, edge + soft, shape);
	float burning = (1.0 - smoothstep(edge, edge + rim_width + soft, shape)) * step(0.001, gone);

	COLOR.rgb = mix(COLOR.rgb, rim.rgb, burning * rim.a);
	COLOR.a *= kept;
}
