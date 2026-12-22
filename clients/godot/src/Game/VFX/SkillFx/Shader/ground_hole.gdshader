// A hole in the ground that a piece of a [VfxEruption] left, drawn on a flat quad. It looks deep because the view ray is
// followed down to the wall. It opens as the piece breaks through and closes once the piece has sunk.

shader_type spatial;
render_mode cull_disabled, depth_draw_never, shadows_disabled;

group_uniforms Color;
uniform vec3 primary_color : source_color = vec3(0.5, 0.36, 0.22);
uniform vec3 secondary_color : source_color = vec3(0.34, 0.23, 0.13);
uniform vec3 tertiary_color : source_color = vec3(0.05, 0.03, 0.02);

group_uniforms Shape;
// Over the half width of the quad.
uniform float depth : hint_range(0.1, 5.0) = 1.6;
uniform float raggedness : hint_range(0.0, 0.4) = 0.13;
// The torn earth around it.
uniform float crumbs : hint_range(0.0, 0.4) = 0.12;

group_uniforms Animation;
uniform float elapsed = 0.0;
uniform float rise_seconds = 0.16;
uniform float stand_seconds = 0.7;
uniform float sink_seconds = 0.4;
uniform float hole_seconds = 0.8;

varying flat float open;
varying flat float piece;
varying vec3 local;
varying vec3 local_camera;

float ragged(vec2 way) {
	float angle = atan(way.y, way.x);
	return 1.0 - raggedness * (0.5 + 0.5 * sin(angle * 3.0 + piece * 40.0)) * (0.6 + 0.4 * sin(angle * 7.0 + piece * 90.0));
}

void vertex() {
	piece = INSTANCE_CUSTOM.y;
	float age = elapsed - INSTANCE_CUSTOM.x;
	float closing = clamp((age - rise_seconds - stand_seconds - sink_seconds) / max(hole_seconds, 0.01), 0.0, 1.0);
	open = clamp(age / rise_seconds, 0.0, 1.0) * (1.0 - closing * closing);
	local = VERTEX * 2.0;
	local_camera = (inverse(MODEL_MATRIX) * vec4(CAMERA_POSITION_WORLD, 1.0)).xyz * 2.0;
	// A little nearer to the camera at the same place on the screen, so that uneven ground does not cut into it.
	POSITION = PROJECTION_MATRIX * vec4((MODELVIEW_MATRIX * vec4(VERTEX, 1.0)).xyz * 0.994, 1.0);
}

void fragment() {
	float away = length(local.xz);
	float reach = (1.0 - crumbs) * open * ragged(local.xz);
	if (open <= 0.0 || away > reach + crumbs * open) {
		discard;
	}
	if (away > reach) {
		ALBEDO = mix(primary_color, secondary_color, fract(sin(dot(floor(local.xz * 14.0), vec2(12.9, 78.2)) + piece) * 43758.5));
		ALPHA = 1.0 - smoothstep(reach, reach + crumbs * open, away);
	} else {
		vec3 ray = normalize(local - local_camera);
		// Where the ray leaves the round shaft.
		float a = dot(ray.xz, ray.xz);
		float b = dot(local.xz, ray.xz);
		float c = away * away - reach * reach;
		float wall = (-b + sqrt(max(b * b - a * c, 0.0))) / max(a, 0.0001);
		float down = clamp(-ray.y * wall / (depth * max(open, 0.05)), 0.0, 1.0);
		ALBEDO = mix(secondary_color, tertiary_color, pow(down, 0.35));
	}
	ROUGHNESS = 1.0;
	SPECULAR = 0.0;
}
