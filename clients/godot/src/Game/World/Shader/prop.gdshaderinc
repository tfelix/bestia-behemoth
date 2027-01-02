// Everything solid in the world that is neither a tree nor ground cover. prop.gdshader draws it as it is,
// structure_piece.gdshader is the same with PROP_BUILDING, whose storeys over the player dissolve.
//
// One mesh is one draw: a model that needs several textures names a layer per vertex in UV2.x instead of having a
// surface for each. What differs between two objects with one material is an instance uniform.

#include "res://Game/World/Shader/weather_cover.gdshaderinc"
#ifdef PROP_BUILDING
#include "res://Game/World/Shader/building_cutaway.gdshaderinc"
#endif

// Reads the layers below at UV2.x instead of the single textures.
uniform bool layered = false;
uniform sampler2DArray albedo_layers : source_color, filter_linear_mipmap_anisotropic, repeat_enable;
uniform sampler2DArray normal_layers : filter_linear_mipmap_anisotropic, repeat_enable;
uniform float layer_roughness[5];
// Times the albedo's alpha.
uniform float layer_metallic[5];

uniform sampler2D albedo_texture : source_color, hint_default_white, filter_linear_mipmap_anisotropic, repeat_enable;
uniform sampler2D emission_texture : source_color, hint_default_black, filter_linear_mipmap_anisotropic, repeat_enable;
uniform float emission_energy = 1.0;
uniform float roughness : hint_range(0.0, 1.0) = 0.9;
uniform float metallic : hint_range(0.0, 1.0) = 0.0;
uniform float specular : hint_range(0.0, 1.0) = 0.5;

// Wet and snow look as weather_overlay.gdshader lays them over everything else.
group_uniforms weather;
uniform vec3 snow_colour : source_color = vec3(0.92, 0.94, 0.96);
uniform float snow_melt_celsius = 1.0;
uniform float wet_darkening : hint_range(0.0, 1.0) = 0.65;
uniform float wet_roughness : hint_range(0.0, 1.0) = 0.45;
uniform float snow_roughness : hint_range(0.0, 1.0) = 0.85;
group_uniforms;

// Set on a node only where it differs: every node with one takes a block of Godot's instance buffer.
instance uniform vec4 prop_colour : source_color = vec4(1.0);
// Light the prop gives off in its own colour.
instance uniform float prop_glow = 0.0;
// 1 for what stands under a roof.
instance uniform float prop_dry = 0.0;

varying vec3 world_position;
varying float open_sky;
varying flat int layer;

#ifdef PROP_BUILDING
// UV2.y is the quarter of a piece a vertex is in, and COLOR how much sky each of the four sees. On a column's roofs,
// which are one mesh, it is ROOF: CUSTOM0.xy is then a place inside the building, and the roof goes from the ridge
// down. A piece goes all at once, or a cut through a wall would look into it. Its INSTANCE_CUSTOM holds the way from
// the piece to the cells it may belong to, xy and zw: a player's wall has its building on either side.
const int ROOF = 4;
// Just under the top of a wall, which a roof on either side of it covers.
const float WALL_TOP = 3.05;

// The light along the edge of what is dissolving.
uniform vec3 edge_colour : source_color = vec3(1.0, 0.72, 0.34);
uniform float edge_glow = 1.6;
uniform float edge_width : hint_range(0.0, 0.5) = 0.1;
// Crumbs per metre.
uniform float grain_scale = 2.6;

varying float stands_at;
varying flat vec2 buildings;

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
#endif

void vertex() {
	world_position = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
	layer = int(round(UV2.x));
	open_sky = 1.0 - prop_dry;
#ifdef PROP_BUILDING
	int quarter = int(round(UV2.y));
	vec3 origin = MODEL_MATRIX[3].xyz;
	if (quarter == ROOF) {
		stands_at = world_position.y;
		buildings = cutaway_buildings_at(CUSTOM0.xy);
	} else {
		stands_at = origin.y;
		buildings = max(
			cutaway_buildings_at(origin.xz + INSTANCE_CUSTOM.xy), cutaway_buildings_at(origin.xz + INSTANCE_CUSTOM.zw));
		bool is_wall_top = VERTEX.y > WALL_TOP && NORMAL.y > 0.5;
		open_sky *= is_wall_top ? min(min(COLOR.r, COLOR.g), min(COLOR.b, COLOR.a)) : COLOR[quarter];
	}
#endif
}

void fragment() {
	vec3 emission = vec3(0.0);
#ifdef PROP_BUILDING
	float gone = cutaway_gone(buildings, stands_at);
	if (gone > 0.0) {
		vec3 at = world_position * grain_scale;
		float grain = clamp((noise(at) * 0.7 + noise(at * 3.1) * 0.3 - 0.15) / 0.7, 0.0, 0.999);
		if (grain < gone) {
			discard;
		}
		emission = edge_colour * edge_glow * smoothstep(edge_width, 0.0, grain - gone) * smoothstep(0.0, 0.1, gone);
	}
#endif

	vec4 texel;
	float rough = roughness;
	float metal = metallic;
	if (layered) {
		vec3 at = vec3(UV, float(layer));
		texel = texture(albedo_layers, at);
		NORMAL_MAP = texture(normal_layers, at).rgb;
		rough = layer_roughness[layer];
		metal = layer_metallic[layer] * texel.a;
	} else {
		texel = texture(albedo_texture, UV);
		emission += texture(emission_texture, UV).rgb * emission_energy;
	}

	vec3 albedo = texel.rgb * prop_colour.rgb;
#ifndef PROP_BUILDING
	albedo *= COLOR.rgb;
#endif
	emission += albedo * prop_glow;

	float up = normalize((INV_VIEW_MATRIX * vec4(NORMAL, 0.0)).xyz).y;
	vec2 cover = weather_cover(world_position, up, 1.0, snow_melt_celsius) * open_sky;
	albedo = mix(albedo * mix(1.0, wet_darkening, cover.y), snow_colour, cover.x);

	ALBEDO = albedo;
	ROUGHNESS = mix(mix(rough, min(rough, wet_roughness), cover.y), snow_roughness, cover.x);
	METALLIC = metal * (1.0 - cover.x);
	SPECULAR = mix(specular, 0.5, max(cover.x, cover.y));
	EMISSION = emission * (1.0 - cover.x);
}
