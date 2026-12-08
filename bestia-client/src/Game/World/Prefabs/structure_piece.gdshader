shader_type spatial;
// Two-sided: a pitched roof is single triangles, seen from above and, through the cut-away, from below.
render_mode cull_disabled;

// Building pieces, tinted per instance, with the storeys above the player cut away while they stand under a roof.
// One material for every piece of every column, so StaticEntityRenderer sets the cut once for all of them.

uniform bool cut_active = false;
// Where the player stands, in world space; only its x and z are read.
uniform vec3 cut_centre = vec3(0.0);
// Everything above this world height, near the player, is not drawn.
uniform float cut_height = 0.0;
// How far round the player the cut reaches: more than the widest building, less than a street.
uniform float cut_radius = 14.0;

varying vec3 world_position;

void vertex() {
	world_position = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
}

void fragment() {
	if (cut_active && world_position.y > cut_height && distance(world_position.xz, cut_centre.xz) < cut_radius) {
		discard;
	}
	ALBEDO = COLOR.rgb;
}
