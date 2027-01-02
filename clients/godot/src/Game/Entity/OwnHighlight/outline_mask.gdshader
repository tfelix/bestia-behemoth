// Marks the pixels a body covers, for outline.gdshader to leave out. Draws nothing. Grass has the stencil value 1.
shader_type spatial;
render_mode unshaded, cull_disabled, depth_draw_never, shadows_disabled;
stencil_mode write, compare_always, 2;

void fragment() {
	ALBEDO = vec3(0.0);
	ALPHA = 0.0;
}
