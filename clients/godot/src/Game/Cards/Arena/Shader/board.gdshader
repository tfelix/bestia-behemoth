shader_type spatial;
render_mode diffuse_burley, specular_schlick_ggx;
// Stone, wood and bronze of the board: the colour comes from the vertices, this adds the grain.

uniform sampler2D grain : filter_linear_mipmap, repeat_enable, hint_default_white;
// Tiles of grain per metre along each axis; uneven for the long grain of wood.
uniform vec3 grain_scale = vec3(0.6);
uniform float grain_depth : hint_range(0.0, 1.0) = 0.35;
uniform float metallic : hint_range(0.0, 1.0) = 0.0;
uniform float roughness : hint_range(0.0, 1.0) = 0.85;
uniform vec3 tint : source_color = vec3(1.0);

varying vec3 v_place;
varying vec3 v_facing;

void vertex() {
	v_place = VERTEX;
	v_facing = abs(NORMAL);
}

void fragment() {
	vec3 share = pow(v_facing, vec3(4.0));
	share /= share.x + share.y + share.z;
	vec3 at = v_place * grain_scale;
	float value = texture(grain, at.zy).r * share.x + texture(grain, at.xz).r * share.y + texture(grain, at.xy).r * share.z;
	float worn = 1.0 + (value - 0.5) * 2.0 * grain_depth;
	ALBEDO = COLOR.rgb * tint * worn;
	METALLIC = metallic;
	ROUGHNESS = clamp(roughness + (0.5 - value) * 0.25, 0.05, 1.0);
	SPECULAR = 0.35;
}
