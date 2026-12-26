shader_type spatial;
// Two-sided: a gable end is a single sheet.
render_mode cull_disabled;

// Building pieces and pitched roofs, with the storeys above the player cut away while they stand under a roof.
// One material for every piece of every column, so StructurePieceModels sets the cut once for all of them.
//
// UV2.x is the texture layer. UV2.y is 1 on a column's roofs, which are one mesh and are cut pixel by pixel. A piece is
// left out whole: a cut through a wall would look into it.

uniform sampler2DArray albedo_layers : source_color, filter_linear_mipmap_anisotropic, repeat_enable;
uniform sampler2DArray normal_layers : filter_linear_mipmap_anisotropic, repeat_enable;

uniform bool cut_active = false;
// Where the player stands, in world space; only its x and z are read.
uniform vec3 cut_centre = vec3(0.0);
// What stands above this world height, near the player, is not drawn.
uniform float cut_height = 0.0;
// How far round the player the cut reaches: more than the widest building, less than a street.
uniform float cut_radius = 14.0;

// Plaster, wood, brick, tiles, glass: the layer order of build_structure_pieces.py.
const float LAYER_ROUGHNESS[5] = float[](0.95, 0.8, 0.9, 0.75, 0.2);

varying vec3 cut_position;
varying flat int layer;

void vertex() {
	cut_position = UV2.y > 0.5 ? (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz : MODEL_MATRIX[3].xyz;
	layer = int(round(UV2.x));
}

void fragment() {
	if (cut_active && cut_position.y > cut_height && distance(cut_position.xz, cut_centre.xz) < cut_radius) {
		discard;
	}
	vec3 texel = vec3(UV, float(layer));
	ALBEDO = texture(albedo_layers, texel).rgb;
	NORMAL_MAP = texture(normal_layers, texel).rgb;
	ROUGHNESS = LAYER_ROUGHNESS[layer];
}
