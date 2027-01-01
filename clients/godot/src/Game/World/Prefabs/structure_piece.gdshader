shader_type spatial;
// Two-sided: a gable end is a single sheet.
render_mode cull_disabled;

// Building pieces and pitched roofs, with what stands over the player's storey dissolved while they are in the building.
//
// UV2.x is the texture layer. UV2.y is 1 on a column's roofs, which are one mesh: CUSTOM0.xy is then a place inside the
// building, and the roof goes from the ridge down. A piece goes all at once, or a cut through a wall would look into it.
// Its INSTANCE_CUSTOM holds the way from the piece to the cells it may belong to, xy and zw: a player's wall has its
// building on either side.

#include "res://Game/World/Shader/building_cutaway.gdshaderinc"

uniform sampler2DArray albedo_layers : source_color, filter_linear_mipmap_anisotropic, repeat_enable;
uniform sampler2DArray normal_layers : filter_linear_mipmap_anisotropic, repeat_enable;

// The light along the edge of what is dissolving.
uniform vec3 edge_colour : source_color = vec3(1.0, 0.72, 0.34);
uniform float edge_glow = 1.6;
uniform float edge_width : hint_range(0.0, 0.5) = 0.1;
// Crumbs per metre.
uniform float grain_scale = 2.6;

// Plaster, wood, brick, tiles, glass: the layer order of build_structure_pieces.py.
const float LAYER_ROUGHNESS[5] = float[](0.95, 0.8, 0.9, 0.75, 0.2);

varying vec3 world_position;
varying float stands_at;
varying flat vec2 buildings;
varying flat int layer;

float hash(vec3 cell) {
	cell = fract(cell * vec3(0.1031, 0.1030, 0.0973));
	cell += dot(cell, cell.yzx + 33.33);
	return fract((cell.x + cell.y) * cell.z);
}

float noise(vec3 at) {
	vec3 cell = floor(at);
	vec3 part = smoothstep(0.0, 1.0, at - cell);
	vec2 o = vec2(0.0, 1.0);
	return mix(
		mix(mix(hash(cell + o.xxx), hash(cell + o.yxx), part.x), mix(hash(cell + o.xyx), hash(cell + o.yyx), part.x), part.y),
		mix(mix(hash(cell + o.xxy), hash(cell + o.yxy), part.x), mix(hash(cell + o.xyy), hash(cell + o.yyy), part.x), part.y),
		part.z);
}

void vertex() {
	vec3 origin = MODEL_MATRIX[3].xyz;
	world_position = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
	if (UV2.y > 0.5) {
		stands_at = world_position.y;
		buildings = cutaway_buildings_at(CUSTOM0.xy);
	} else {
		stands_at = origin.y;
		buildings = max(
			cutaway_buildings_at(origin.xz + INSTANCE_CUSTOM.xy), cutaway_buildings_at(origin.xz + INSTANCE_CUSTOM.zw));
	}
	layer = int(round(UV2.x));
}

void fragment() {
	float gone = cutaway_gone(buildings, stands_at);
	if (gone > 0.0) {
		vec3 at = world_position * grain_scale;
		float grain = clamp((noise(at) * 0.7 + noise(at * 3.1) * 0.3 - 0.15) / 0.7, 0.0, 0.999);
		if (grain < gone) {
			discard;
		}
		EMISSION = edge_colour * edge_glow * smoothstep(edge_width, 0.0, grain - gone) * smoothstep(0.0, 0.1, gone);
	}

	vec3 texel = vec3(UV, float(layer));
	ALBEDO = texture(albedo_layers, texel).rgb;
	NORMAL_MAP = texture(normal_layers, texel).rgb;
	ROUGHNESS = LAYER_ROUGHNESS[layer];
}
