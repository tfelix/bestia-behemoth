// The ragged burning edge around a rift's hole, on a quad half as big again as the hole's.
// Cut down from portal_glow.gdshader of Binbun's Godot Portal VFX (CC0).

shader_type spatial;
render_mode unshaded, fog_disabled, shadows_disabled, depth_draw_never;

uniform sampler2D noise_texture : repeat_enable;

uniform vec4 rim_colour : source_color = vec4(0.72, 0.9, 1.0, 1.0);
uniform vec4 depth_colour : source_color = vec4(0.74, 0.1, 0.84, 1.0);
uniform float brightness = 1.2;
uniform float open_amount : hint_range(0.0, 1.0) = 1.0;
uniform float shape_warp : hint_range(0.0, 1.0) = 0.3;

float from_middle(vec2 uv, float opened) {
	return clamp(length(uv * 2.0 - 1.0) / max(opened, 0.001), 0.0, 1.0);
}

float flicker(vec2 uv, float scale) {
	vec2 at = (uv * 2.0 - 1.0) * scale;
	vec2 polar = vec2(atan(at.x, at.y), length(at)) / PI + TIME * vec2(0.05, 0.1);
	return texture(noise_texture, polar * vec2(scale, 1.0)).r;
}

void vertex() {
	float bulge = pow(1.0 - from_middle(UV, open_amount), 0.2) * 2.0 - 1.5;
	VERTEX += NORMAL * bulge * 0.4 * pow(open_amount, 8.0);
}

void fragment() {
	float inner = 1.0 - from_middle(UV, open_amount);
	// Clears the middle, where the hole shows.
	float hole = pow(clamp(inner - 0.43, 0.0, 1.0), 0.5) * 1.5;

	float flames = clamp((1.0 - from_middle(UV, sqrt(open_amount))) * 2.4, 0.0, 1.0) - hole;
	float warp = flicker(UV, 3.0) * shape_warp;
	flames = clamp(flames - (1.0 - flicker(UV * (1.0 - warp), 1.0)), 0.0, 1.0);

	float edge = pow(clamp(inner * 2.4, 0.0, 1.0), 3.0) - hole;
	edge = clamp((edge - 0.5) / 0.45, 0.0, 1.0);

	float burning = smoothstep(0.39, 0.41, flames + edge * 0.5);
	if (burning < 0.01) {
		discard;
	}

	ALBEDO = mix(depth_colour.rgb, rim_colour.rgb, burning) * brightness;
	ALPHA = burning;
}
