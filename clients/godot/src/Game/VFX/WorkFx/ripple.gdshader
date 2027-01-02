// A ring that runs outwards over water, on a flat quad.

shader_type spatial;

render_mode cull_disabled, specular_disabled, shadows_disabled;

uniform vec3 colour : source_color = vec3(0.9, 0.96, 1.0);
uniform float width : hint_range(0.01, 0.5) = 0.12;

varying float v_age;

void vertex() {
	v_age = clamp(INSTANCE_CUSTOM.y / max(INSTANCE_CUSTOM.w, 0.001), 0.0, 1.0);
}

void fragment() {
	float from_middle = length(UV * 2.0 - 1.0);
	float ring = 0.15 + 0.85 * sqrt(v_age);
	float thickness = width * (1.0 - v_age);
	if (from_middle > ring || from_middle < ring - thickness) {
		discard;
	}
	ALBEDO = colour;
	ROUGHNESS = 1.0;
}
