// A dropped item's inventory icon, turned to the camera about the world's up like a Y-billboard Sprite3D.
//
// Its depth is pulled toward the camera so the grass around the drop no longer covers it, while a wall or a
// tree trunk thicker than the pull still does. Only the depth moves: the icon stays where it is on screen.

shader_type spatial;

render_mode unshaded, cull_disabled, shadows_disabled;

uniform sampler2D icon : source_color, filter_nearest;

// Metres. Enough to clear a tall blade between the camera and the drop's base under a steep camera.
uniform float depth_pull : hint_range(0.0, 5.0) = 1.5;

void vertex() {
	MODELVIEW_MATRIX = VIEW_MATRIX * mat4(
			vec4(normalize(cross(vec3(0.0, 1.0, 0.0), INV_VIEW_MATRIX[2].xyz)), 0.0),
			vec4(0.0, 1.0, 0.0, 0.0),
			vec4(normalize(cross(INV_VIEW_MATRIX[0].xyz, vec3(0.0, 1.0, 0.0))), 0.0),
			MODEL_MATRIX[3]);

	vec4 view_position = MODELVIEW_MATRIX * vec4(VERTEX, 1.0);
	vec4 clip = PROJECTION_MATRIX * view_position;
	// Never past the camera, where the projection would flip it.
	float pulled_z = min(view_position.z + depth_pull, -0.05);
	vec4 pulled = PROJECTION_MATRIX * vec4(view_position.xy, pulled_z, 1.0);
	POSITION = vec4(clip.xy, pulled.z / pulled.w * clip.w, clip.w);
}

// ALPHA is left alone: it starts at 1 - GeometryInstance3D.transparency, which is how a drop held for
// someone else fades.
void fragment() {
	vec4 texel = texture(icon, UV);
	if (texel.a < 0.5) {
		discard;
	}
	ALBEDO = texel.rgb;
}
