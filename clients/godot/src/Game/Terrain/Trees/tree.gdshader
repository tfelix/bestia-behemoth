// Every tree and stump under Game/Terrain/Trees: bark, leaf cards, the solid inner crown under them and a stump's
// end grain, in one material so a tree is one draw per pass. Bound in place of the glTF's own material by each
// model's import settings, so a tree drawn anywhere gets it without the renderer knowing.
//
// **The U coordinate says which part a vertex belongs to.** Leaf cards keep theirs (-1 to 2), the bark is moved
// to 4 and up, the inner crown sits at -3 and the end grain at -6 to -5. Moved by whole numbers, so a repeating
// sampler reads the same texels.
//
// **Why the stock material looked black.** Each card is a flat quad lit by its own face normal, so in a crown of
// hundreds of them every card turned from the sun drops to ambient, and the crown shadows its own interior on
// top of that. Quaternius' previews use a foliage shader of his own that the free pack does not ship. This is
// ours, and it does what such shaders do: light the crown as one rounded mass rather than as its cards.
//
// **It colours the leaves itself.** The pack ships each leaf texture twice: a white mask (`Leaves_NormalTree`,
// `Leaf_Pine`), meant for exactly this, and a flat pre-tinted `_C` copy that the glTFs reference. The `_C` copy
// is one green everywhere, which is most of why the stock trees read flatter than the previews. Here the mask
// gives the shape and the crown gives the colour: deep at the foot, bright at the top, warm where the sun hits,
// and a little different per tree.
//
// The models stand on their own origin with the trunk up the y axis and no node transform, so model space is
// enough to know where in the crown a vertex sits - nothing per model has to be passed in.
shader_type spatial;
// No specular_disabled: light() draws the wet sheen as specular. Dry, light() adds none, so a dry tree looks as
// it did with it.
render_mode cull_disabled, diffuse_lambert;

#include "res://Game/World/Shader/weather_cover.gdshaderinc"

// The leaf shapes: white where there is a leaf, its alpha the cutout.
uniform sampler2D leaf_mask : source_color, filter_linear_mipmap, repeat_disable;
uniform float alpha_cutoff : hint_range(0.0, 1.0) = 0.35;

// Repeated, so the bark's moved U samples the same as the model's own.
uniform sampler2D bark_albedo : source_color, filter_linear_mipmap_anisotropic, repeat_enable;
uniform sampler2D bark_normal : hint_normal, filter_linear_mipmap_anisotropic, repeat_enable;
uniform sampler2D end_grain : source_color, filter_linear_mipmap_anisotropic, repeat_enable;

group_uniforms crown;

// Model-space heights, in metres, of the bottom and the top of the crown for this family. Approximate on
// purpose: the five models of a family differ by a metre or two and only the gradients below read them.
uniform float crown_low = 2.5;
uniform float crown_high = 8.5;

// How far a card's own normal is replaced by the crown's. 1 lights every card as the surface of one blob.
uniform float crown_normal_share : hint_range(0.0, 1.0) = 0.85;

// The leaves' colour at the foot and the inside of the crown, and at its top.
uniform vec3 colour_low : source_color = vec3(0.24, 0.42, 0.10);
uniform vec3 colour_high : source_color = vec3(0.62, 0.80, 0.22);

// The inner crown is darker than the cards, so where it shows between them it reads as depth.
uniform float inner_crown_shade : hint_range(0.0, 1.0) = 0.65;

// How far one tree's colour strays from its neighbours', in brightness and towards yellow. Keyed to where it
// stands, so a forest is not one green and a tree keeps its shade across re-streams.
uniform float tree_variation : hint_range(0.0, 0.5) = 0.18;

group_uniforms light;

// Lambert wrapped past the terminator, so the side away from the sun shades down rather than switches off.
uniform float wrap : hint_range(0.0, 1.0) = 0.55;

// How much of the sun a card keeps in full shadow. The crown shadowing itself is what made the inside black.
uniform float shadow_floor : hint_range(0.0, 1.0) = 0.5;

// How much of the sun the side of the crown facing away from it keeps: light scattered through a crown
// reaches its far side. A crown whose cards all face outwards would otherwise go nearly black there.
uniform float dark_side_light : hint_range(0.0, 1.0) = 0.2;

// Sun showing through the leaves when the camera looks towards it.
uniform float translucency : hint_range(0.0, 2.0) = 0.5;

// Multiplied into the sun on the faces it hits squarely: the warm, yellowed highlight of a painted canopy. Not a
// source colour, because it is a gain and goes above one.
uniform vec3 sun_tint = vec3(1.18, 1.10, 0.78);

group_uniforms wind;

// How far the top of a crown sways in a wind hard enough to saturate, in metres of the model as authored.
uniform float sway_metres : hint_range(0.0, 2.0) = 0.35;

// The wind speed, in m/s, at which the sway reaches about 63% of `sway_metres` - grass.gdshader's curve.
uniform float wind_reference_speed : hint_range(0.5, 40.0) = 9.0;

uniform float sway_speed : hint_range(0.0, 5.0) = 1.1;

group_uniforms camera;

// Leaves closer to the camera than this, in metres, are dithered out, and are whole again by the far end. The
// camera rides 10 to 45 m behind the player, so a crown between the two otherwise fills the screen with cards
// a few metres from the lens.
uniform float near_fade_from = 2.0;
uniform float near_fade_to = 5.0;

group_uniforms weather;

uniform vec3 snow_colour : source_color = vec3(0.92, 0.94, 0.96);
uniform float snow_melt_celsius : hint_range(-20.0, 20.0) = 1.0;
// The ground's wetness at which a tree is soaked through. A crown and a trunk are wet all over in any real rain,
// long before the ground pools, so a light shower's 0.25 already reads.
uniform float wet_saturation : hint_range(0.05, 1.0) = 0.4;

// Albedo kept when soaked. Bark goes much darker than leaves: water fills its grooves, while a leaf only gets a film.
uniform float bark_wet_darkening : hint_range(0.2, 1.0) = 0.5;
uniform float leaf_wet_darkening : hint_range(0.3, 1.0) = 0.62;

// How much more saturated a soaked leaf is: the film stops the waxy surface scattering white.
uniform float leaf_wet_saturation : hint_range(0.0, 1.0) = 0.12;

// The highlight of the film of water on soaked bark, and of the drops on soaked leaves.
uniform float bark_wet_sheen : hint_range(0.0, 2.0) = 0.6;
uniform float leaf_wet_sheen : hint_range(0.0, 2.0) = 0.9;

// How far, in metres, a leaf card dips when a raindrop hits it in the hardest rain.
uniform float rain_patter_metres : hint_range(0.0, 0.3) = 0.08;

group_uniforms;

// Where the weather is going and how fast, in m/s - the same global the grass sways in. See grass.gdshaderinc.
global uniform vec3 weather_wind;

// How hard rain is falling right now, 0 to 1, as opposed to how wet everything is. Shakes the leaves.
global uniform float weather_rain;

const float PART_LEAF = 0.0;
const float PART_INNER_CROWN = 1.0;
// From here on the parts are solid wood.
const float PART_BARK = 2.0;
const float PART_END_GRAIN = 3.0;

varying flat float part;

// 0 at the foot of the crown and 1 at its top.
varying float crown_v;

// 0 to 1, one per tree.
varying flat float tree_seed;

varying vec3 world_pos;

// 0 to 1, how soaked the surface is. Written by fragment() for light()'s sheen.
varying float soaked;

// 0 to 1: where on a wet leaf a drop sits and catches the light.
varying float droplet;

void vertex() {
	part = UV.x > 3.0 ? PART_BARK : (UV.x < -4.5 ? PART_END_GRAIN : (UV.x < -2.0 ? PART_INNER_CROWN : PART_LEAF));
	crown_v = smoothstep(crown_low, crown_high, VERTEX.y);

	vec3 p3 = fract(vec3(mod(MODEL_MATRIX[3].xz, 512.0).xyx) * 0.1031);
	p3 += dot(p3, p3.yzx + 33.33);
	tree_seed = fract((p3.x + p3.y) * p3.z);

	// Out from the trunk at the foot of the crown, turning up towards its top: the normals of a rounded crown,
	// independent of how the cards happen to face.
	vec2 out_xz = VERTEX.xz / max(length(VERTEX.xz), 0.001);
	float outward = 1.0 - 0.6 * crown_v;
	vec3 crown_normal = normalize(vec3(out_xz.x * outward, mix(0.15, 1.2, crown_v), out_xz.y * outward));
	if (part < PART_BARK) {
		NORMAL = normalize(mix(NORMAL, crown_normal, crown_normal_share));
	}

	// The crown leans downwind and rocks about that lean, more the higher up it is. The bark sways too, so the
	// branches stay in the leaves. In model space and along the wind turned into it, so the sway scales with the
	// tree: the renderer draws these with a yaw and a uniform scale only, which makes the transpose of the basis,
	// over its squared length, its inverse.
	float speed = length(weather_wind);
	vec3 wind_dir = vec3(weather_wind.x, 0.0, weather_wind.z) / max(speed, 0.001);
	vec3 c0 = MODEL_MATRIX[0].xyz;
	vec3 c2 = MODEL_MATRIX[2].xyz;
	vec2 model_dir = vec2(dot(wind_dir, c0) / max(dot(c0, c0), 0.000001), dot(wind_dir, c2) / max(dot(c2, c2), 0.000001));
	float lean = sway_metres * (1.0 - exp(-speed / max(wind_reference_speed, 0.001)));
	float rock = 0.65 + 0.35 * sin(TIME * sway_speed + tree_seed * TAU);
	float flutter = 0.08 * sin(TIME * sway_speed * 5.3 + VERTEX.x * 2.1 + VERTEX.z * 1.7);
	VERTEX.xz += model_dir * length(c0) * lean * crown_v * crown_v * (rock + flutter);

	// Raindrops knock the leaf cards down and they spring back. Each corner keeps its own beat, so a card twitches
	// rather than the crown bobbing as one.
	if (part == PART_LEAF) {
		float beat_seed = fract(sin(dot(VERTEX, vec3(12.9898, 78.233, 37.719))) * 43758.5453);
		float hit = pow(max(sin(TIME * (2.0 + 3.0 * beat_seed) + beat_seed * TAU), 0.0), 24.0);
		VERTEX.y -= rain_patter_metres * clamp(weather_rain, 0.0, 1.0) * hit;
	}

	world_pos = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
}

void fragment() {
	ALPHA_SCISSOR_THRESHOLD = alpha_cutoff;
	droplet = 0.0;

	// A shadow is only the shape: which texels of a leaf card are cut out.
	if (IN_SHADOW_PASS) {
		ALPHA = part == PART_LEAF ? texture(leaf_mask, UV).a : 1.0;
	} else if (part == PART_END_GRAIN) {
		ALBEDO = texture(end_grain, UV).rgb;
		ROUGHNESS = 0.85;
	} else if (part == PART_BARK) {
		// Not times COLOR: the baked shading in the vertex colours is meant for the leaves and blackens the trunk foot.
		ALBEDO = texture(bark_albedo, UV).rgb;
		NORMAL_MAP = texture(bark_normal, UV).rgb;
		ROUGHNESS = 1.0;
	} else {
		vec4 leaf = part == PART_INNER_CROWN ? vec4(1.0) : texture(leaf_mask, UV);
		ALPHA = leaf.a;

		float near = smoothstep(near_fade_from, near_fade_to, length(world_pos - CAMERA_POSITION_WORLD));
		if (fract(52.9829189 * fract(dot(FRAGCOORD.xy, vec2(0.06711056, 0.00583715)))) >= near) {
			discard;
		}

		// The normal is the crown's, so both sides of a card face the same way. The engine has turned the back's round.
		NORMAL = FRONT_FACING ? NORMAL : -NORMAL;

		vec3 crown = mix(colour_low, colour_high, crown_v);
		float jitter = (tree_seed - 0.5) * 2.0 * tree_variation;
		crown *= 1.0 + jitter;
		crown = mix(crown, crown * vec3(1.12, 1.05, 0.7), max(jitter, 0.0));
		crown *= part == PART_INNER_CROWN ? inner_crown_shade : 1.0;
		ALBEDO = leaf.rgb * COLOR.rgb * crown;

		// Zero even when wet: the sky's reflection lands on every card, and on the shaded side of a crown it outshines
		// the green and turns it slate blue. The drops' glint is light()'s instead.
		SPECULAR = 0.0;

		// Cells a fortieth of the leaf texture across, one in five holding a round drop.
		vec2 cell = floor(UV * 40.0);
		float drop_seed = fract(sin(dot(cell, vec2(12.9898, 78.233))) * 43758.5453);
		float bead = smoothstep(0.45, 0.15, length(fract(UV * 40.0) - 0.5));
		droplet = part == PART_LEAF ? smoothstep(0.8, 0.95, drop_seed) * bead : 0.0;
	}

	// The overlay skips these meshes (see WeatherOverlay.HasCutout), so the weather is drawn here.
	if (!IN_SHADOW_PASS) {
		float up = (INV_VIEW_MATRIX * vec4(NORMAL, 0.0)).y;
		vec2 cover = weather_cover(world_pos, up, 1.0, snow_melt_celsius);
		soaked = clamp(cover.y / wet_saturation, 0.0, 1.0);
		if (part >= PART_BARK) {
			ALBEDO *= mix(1.0, bark_wet_darkening, soaked);
			ROUGHNESS = mix(ROUGHNESS, 0.35, soaked);
		} else {
			float grey = dot(ALBEDO, vec3(0.2126, 0.7152, 0.0722));
			ALBEDO = max(mix(vec3(grey), ALBEDO, 1.0 + leaf_wet_saturation * soaked), 0.0);
			ALBEDO *= mix(1.0, leaf_wet_darkening, soaked);
		}
		ALBEDO = mix(ALBEDO, snow_colour, cover.x);
	}
}

void light() {
	if (part >= PART_BARK) {
		DIFFUSE_LIGHT += LIGHT_COLOR * ATTENUATION * max(dot(NORMAL, LIGHT), 0.0) / PI;
	} else {
		// Softened for the sun only. An omni light's attenuation is its falloff too, and flooring that would draw
		// the edge of a torch's range as a hard line.
		float lit = LIGHT_IS_DIRECTIONAL ? mix(shadow_floor, 1.0, ATTENUATION) : ATTENUATION;
		float wrapped = clamp((dot(NORMAL, LIGHT) + wrap) / (1.0 + wrap), 0.0, 1.0);
		float facing = LIGHT_IS_DIRECTIONAL ? mix(dark_side_light, 1.0, wrapped) : wrapped;
		float through = pow(clamp(dot(VIEW, -LIGHT), 0.0, 1.0), 4.0) * translucency * ATTENUATION;
		vec3 warm = mix(vec3(1.0), sun_tint, smoothstep(0.55, 1.0, wrapped) * ATTENUATION);

		// LIGHT_COLOR carries a factor of PI for physically based models, which this takes back out.
		DIFFUSE_LIGHT += LIGHT_COLOR * warm * (facing * lit + through) / PI;
	}

	if (soaked > 0.0) {
		float facing_half = max(dot(NORMAL, normalize(LIGHT + VIEW)), 0.0);
		float sheen = part >= PART_BARK
			? bark_wet_sheen * pow(facing_half, 24.0) * max(dot(NORMAL, LIGHT), 0.0)
			: leaf_wet_sheen * pow(facing_half, 12.0) * droplet;
		SPECULAR_LIGHT += LIGHT_COLOR * ATTENUATION * sheen * soaked / PI;
	}
}
