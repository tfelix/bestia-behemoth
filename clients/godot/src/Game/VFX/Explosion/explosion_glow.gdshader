// A soft round light facing the camera. The game renders without glow, so the explosion brings its own.

shader_type spatial;

render_mode unshaded, blend_add, depth_draw_never, cull_disabled, shadows_disabled, fog_disabled;

uniform sampler2D depth_texture : hint_depth_texture, repeat_disable, filter_nearest;

uniform vec3 inner_colour : source_color = vec3(1.0, 0.8, 0.4);
uniform vec3 outer_colour : source_color = vec3(1.0, 0.25, 0.04);
uniform float falloff : hint_range(0.5, 8.0) = 2.2;
// Moves the light towards the camera, in metres at scale 1, so it shines over what it sits inside of.
uniform float camera_pull : hint_range(0.0, 10.0) = 0.0;
// The distance to a surface behind it, in metres, over which the light fades out instead of being cut.
uniform float soft_metres : hint_range(0.01, 5.0) = 1.2;

instance uniform float strength : hint_range(0.0, 8.0) = 0.0;

void vertex() {
	float size = length(MODEL_MATRIX[0].xyz);
	vec3 centre = (VIEW_MATRIX * vec4(MODEL_MATRIX[3].xyz, 1.0)).xyz;
	centre -= normalize(centre) * camera_pull * size;
	MODELVIEW_MATRIX = mat4(
		vec4(size, 0.0, 0.0, 0.0), vec4(0.0, size, 0.0, 0.0), vec4(0.0, 0.0, size, 0.0), vec4(centre, 1.0));
}

void fragment() {
	float depth = texture(depth_texture, SCREEN_UV).r;
	vec4 behind = INV_PROJECTION_MATRIX * vec4(SCREEN_UV * 2.0 - 1.0, depth, 1.0);
	float room = VERTEX.z - behind.z / behind.w;

	float glow = pow(clamp(1.0 - length(UV * 2.0 - 1.0), 0.0, 1.0), falloff);
	ALBEDO = mix(outer_colour, inner_colour, glow) * strength;
	ALPHA = glow * smoothstep(0.0, soft_metres, room);
}
