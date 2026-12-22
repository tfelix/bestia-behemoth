// The master terrain shader, minus its output stage.
//
// Everything the shipping shader and the debug shader share lives here, which is all of it: they differ only in
// what they do with the result. That split is not tidiness. A debug_view uniform in the shipping shader keeps
// every branch of every view compiled into the hot path, and the texture fetches inside them alive, for a
// feature nobody has running - so the debug views live in a second shader that costs nothing when it is not
// loaded, and this file guarantees the two cannot drift.
//
// WHAT THIS SHADER IS GIVEN, AND WHAT IT IS NOT
//
// The mesh has no UVs and no tangents. Surface nets emits positions, normals, a tint and the slot weights, and
// nothing else - so texture coordinates are derived from world position here, and triplanar mapping is the only
// option rather than a choice between it and a UV path.
//
// It is also never told what biome it is in, because the server never says. The materialiser already decided:
// a beach is sand because the generator capped those columns with sand, and the mesher turned that into a
// weight. So there is no biome branching here and there is nowhere for any to go, which is the property that
// keeps this one shader for the whole world.
//
// SLOTS
//
// Sixteen fixed texture layers, weighted per vertex - not four material indices plus four weights. On a
// surface-nets mesh one vertex is shared by every quad around it, so a triangle routinely spans three
// materials, and an index interpolated across it means nothing. Fixing the layer to the channel makes
// interpolation exactly right instead: three corners of grass, sand and rock become a real three-way blend.
//
// The layer order is BlockAppearance.SurfaceSlot's ordinals and is a wire format between that file and this
// one:
//
//     0 NEUTRAL   1 GRASS   2 DRY_GRASS   3 SAND   4 SOIL   5 ROCK   6 SNOW   7 WETLAND   8 SCORCHED
//
// Nine are named; 9 to 15 exist because the vertex format reaches that far and no block maps to them yet.
// Slot 7 was held in reserve for the first material that genuinely needed its own texture rather than a tint
// over somebody else's, and MUD spent it: a bog on the soil layer was a ploughed field in a darker brown,
// because wetness is not a grain and no tint supplies one. SCORCHED is the same argument, and is what took the
// count from eight to sixteen - four RGBA8 vertex attributes, which is every one Godot offers.

// The slot count is written as a literal 16 throughout rather than as a name.
//
// Not a style choice - Godot's shader preprocessor only runs for a shader loaded from a path, and it gives up
// on the whole file if it dislikes any directive, silently handing the raw text with its '#'s to the tokenizer.
// The failure is reported at the '#' rather than at the cause, so preprocessor use here is worth keeping to the
// one directive that earns it, which is #include. See TERRAIN_SLOTS in BlockAppearance for the authority on
// this number; anything that changes it changes the vertex format anyway.

// Slot ordinals the shader itself has to name. Everything else it treats as opaque, which is the point of the
// encoding - but slope has to know what rock is, weather has to know what snow is, and the far-field
// correction at the bottom of terrain_surface has to know what grass is.
const int TERRAIN_SLOT_GRASS = 1;
const int TERRAIN_SLOT_SOIL = 4;
const int TERRAIN_SLOT_ROCK = 5;
const int TERRAIN_SLOT_SNOW = 6;
const int TERRAIN_SLOT_SCORCHED = 8;
const int TERRAIN_SLOT_TRODDEN = 9;
const int TERRAIN_SLOT_COBBLESTONE = 11;
const int TERRAIN_SLOT_CORRUPTED = 12;

// How well water stands on each slot, in the layer order above: grass and sand drink it, snow buries it.
const float TERRAIN_HOLDS_WATER[16] = {
	1.0, 0.5, 0.5, 0.2, 1.0, 1.0, 0.0, 1.0, 0.9, 1.0, 1.0, 1.0, 0.7, 1.0, 1.0, 1.0
};

// Below this a slot contributes less than half a byte of weight and is not worth a texture fetch.
const float TERRAIN_WEIGHT_EPSILON = 0.002;

// Below this a triplanar axis contributes less than the dither in an 8-bit channel. Flat ground is almost
// entirely one axis, so this is what keeps the common case at one fetch per slot rather than three.
const float TERRAIN_AXIS_EPSILON = 0.001;

group_uniforms Textures;

// RGB albedo, A height. Height is unused until the phase that blends by it; it rides along because a second
// array for one channel would double the samplers for nothing.
//
// The filter is not decoration. Terrain is seen at grazing angles almost exclusively, which is precisely where
// isotropic filtering turns a ground texture into grey mush, and repeat_enable is not optional at all - every
// coordinate here is a world position in tiles and is far outside 0..1.
uniform sampler2DArray albedo_height : source_color, filter_linear_mipmap_anisotropic, repeat_enable;

// RG tangent normal, B roughness, A ambient occlusion. Linear, not source_color - none of these four channels
// is a colour, and putting them through an sRGB curve would bend every one of them.
uniform sampler2DArray normal_rough_ao : filter_linear_mipmap_anisotropic, repeat_enable;

group_uniforms;

group_uniforms Surface;

// How much of the normal map to apply. Zero is the geometric surface alone, which is the comparison worth
// having when lighting looks wrong: if it looks the same at zero and at one, the normals never arrived.
uniform float normal_strength : hint_range(0.0, 2.0) = 1.0;

// How much the texture's ambient occlusion darkens it.
uniform float ao_strength : hint_range(0.0, 1.0) = 1.0;

// Reflectance at normal incidence, on Godot's own scale where 0.5 is the 4% every dielectric has.
//
// Zero was hardcoded here until the slots carried real roughness. The reason was sound at the time and is
// worth keeping written down: the sky is near-white and terrain is mostly large and flat, so a broad specular
// lobe over a surface that was uniformly fully rough put a sheet of sky back into the camera, which reads on
// screen as "the material did not apply" because it is indistinguishable from Godot's white fallback.
//
// What changed is that roughness is now measured per texel rather than assumed - grass runs 0.65 to 1.0
// across its blades - so the lobe has somewhere to vary and the highlight lands on the wet-looking parts of
// the grain instead of on everything at once. It ships at zero anyway, because turning it on is a decision
// about how the whole world looks rather than a fix, and the terrain testbed is where that decision is
// cheapest to make. Puddles have a specular of their own.
uniform float specular : hint_range(0.0, 1.0) = 0.5;

group_uniforms;

group_uniforms Slots;

// Metres per texture tile, per slot. Larger is coarser.
uniform float slot_uv_scale[16];

// What colour the slot's texture already is, so that the per-vertex tint can be applied as a correction to it
// rather than as a multiply.
//
// A multiply is the obvious thing and it is wrong: palette colours run about 0.5 and a photographic albedo runs
// about 0.45, so albedo * tint lands near 0.22 and the whole world comes out muddy. Dividing by what the
// texture already is makes a material whose texture matches its palette colour a no-op, and makes gold ore a
// correction from granite towards gold rather than a darkening of both.
//
// White is the right default because an unauthored slot is a white placeholder: tint / 1.0 is the tint, so the
// shader reproduces the vertex-colour renderer it replaces exactly. That is the bisect point when something
// looks wrong later - set tint_strength to 1 against white and any remaining difference is not in this file.
// Already linear, so no source_color hint: TerrainSlotTextures averages the decoded texture rather than its
// storage bytes, which is the space the division below happens in. Tagging it source_color would decode it a
// second time and brighten every material by the same wrong amount.
uniform vec3 slot_reference_tint[16];

// Each slot's own palette colour, for the runner-up of a blend; negative for a slot no material uses. Set by
// TerrainMaterials from BlockAppearance.SlotColours, in the same space as the vertex tint.
uniform vec3 slot_palette[16];

// Where each slot's tiling is measured from, in world metres, snapped by the CPU to a whole number of that
// slot's own tiles.
//
// This exists for precision and not for art. Vertices carry absolute world coordinates and the world is 128 km
// across, so a raw world-space UV reaches ~64000 tiles, where a float's spacing is coarser than the difference
// between two adjacent pixels' coordinates. The value would survive that; its DERIVATIVE would not, and the
// derivative is what picks the mip level - so the artefact is not a shifted texture, it is a shimmering one,
// worst close to the camera. Subtracting a nearby origin first keeps the whole calculation small.
//
// Snapped per slot rather than to one shared grid so that no constraint falls on slot_uv_scale. A shared grid
// would have to be a common multiple of every slot's tile size, and an artist typing 3.0 into one of these
// would make the texture jump each time the origin moved.
uniform vec3 slot_uv_origin[16];

// How much a slot's height map is allowed to decide the blend, per slot. Zero blends it linearly by weight
// alone; high values let its crevices fill and its ridges stand out through whatever it borders.
//
// Per slot because materials differ in how much relief they have any business asserting. Gravel and rock should
// push through grass at their edges; snow and sand are drifts that settle into whatever they land on and should
// mostly not.
uniform float slot_height_contrast[16];

group_uniforms;

group_uniforms Blending;

// The band, in height units, over which two materials are both visible.
//
// Small values give a crisp interlocking edge - grass in the cracks, rock proud of it - and large ones fade back
// towards a plain linear blend. Too small and the boundary aliases, because it becomes a step function sampled
// once per pixel.
uniform float height_blend_range : hint_range(0.01, 1.0) = 0.15;

group_uniforms;

group_uniforms Tint;

// How much of the per-vertex tint to apply. Zero shows the textures as authored, which is how you tell a
// texture problem from a palette problem.
uniform float tint_strength : hint_range(0.0, 1.0) = 1.0;

// Whether the palette's colours are read as sRGB or as linear.
//
// Off used to be the default, matching what the vertex-colour renderer did so that turning this shader on did
// not silently restyle the world. It was already suspect - BlockAppearance picks values like GRANITE
// 0.60/0.56/0.55 as "what grey granite looks like", and rendering them as linear puts them on screen around
// 0.80, which is why bare rock read closer to white than to stone - but it was arguably a matter of taste
// while every slot was grey placeholder noise.
//
// **Photographic albedo settled it, and not on taste.** The correction below is `tint / slot_reference_tint`,
// and its whole contract is that a material whose texture already matches its palette colour comes out
// unchanged. That identity only holds if the two are measured in the same space, and they are not when this is
// off: the reference is the mean of the sRGB-decoded texture, so dividing a raw sRGB tint by it is a ratio
// between two different encodings. On a grey placeholder that is invisible - R, G and B are equal, so the
// error is a uniform brightness shift. On the grass pack, whose linear mean is (0.173, 0.271, 0.041), it is a
// per-channel ratio of (1.62, 1.66, 4.69), and a 4.7x lift in blue alone is not a brightness shift, it is
// desaturation: rich green art rendered as pale mint. Decoding the tint first gives (0.37, 0.63, 0.74), which
// is the gentle darkening towards the palette that this was always meant to be.
uniform bool tint_is_srgb = true;

group_uniforms;

group_uniforms Triplanar;

// How sharply the projection favours the dominant axis. Low values smear a texture across a corner; high ones
// make the transition abrupt. Above about four, flat ground is one fetch per slot instead of three.
//
// Worth keeping high also because the normal it is fed is noisy: surface nets derives it from a difference of a
// box-blurred field, so it wobbles at one-voxel features in a way a smooth analytic normal would not.
uniform float triplanar_sharpness : hint_range(1.0, 16.0) = 6.0;

group_uniforms;

group_uniforms Slope;

// Where loose cover starts giving way to bare rock, and where it has entirely gone. Slope is zero on flat
// ground and one on a vertical face.
//
// Both are overwritten at load by TerrainMaterials.SetWalkableSlope, from the steepest slope a player can
// actually walk: cover begins to go exactly where walking stops, so the terrain tells a player what the
// server will refuse. The values below are what the editor shows with no server attached.
uniform float cliff_start : hint_range(0.0, 1.0) = 0.35;
uniform float cliff_end : hint_range(0.0, 1.0) = 0.62;

group_uniforms;

group_uniforms GroundMarks;

// What has lasted on the ground: burnt, walked bare, bled on, broken open. One texel per square metre, one
// mark per channel, in the order `GroundLayer` declares.
//
// **Not a vertex attribute, and that is the whole point.** All four CUSTOM channels are already spent on the
// material splat, and a per-vertex weight could never draw a footprint anyway - terrain vertices are a metre
// apart. Sampling by world position also means a mark costs no remesh: the ground changes the frame the
// texture does.
//
// `repeat_enable` is what makes the addressing toroidal. The texture covers a fixed span of world and wraps,
// so walking scrolls through it instead of reuploading it; the span is wider than the view, so two columns
// on screen can never land on the same texel.
//
// `hint_default_transparent` is load bearing, not tidiness. An unset `sampler2D` in Godot reads as **white**,
// which here means every channel at full strength - the whole world burnt, trodden and bloodied at once, and
// every metre of snow cut open. Anything that draws terrain without a mark texture (the testbed, a shader
// that loaded before the renderer ran) has to get clean ground instead.
uniform sampler2D ground_marks : filter_linear, repeat_enable, hint_default_transparent;

// Metres the whole texture spans before it repeats. Must exceed the view diameter - see above.
uniform float ground_marks_extent = 512.0;

// Global fade, for turning the whole system down without touching what the server stores.
uniform float ground_marks_strength : hint_range(0.0, 1.0) = 1.0;

// How much a disturbed metre cuts into lying snow. Snow is the one thing a print shows in without any art.
uniform float ground_marks_disturb_snow : hint_range(0.0, 1.0) = 0.85;

// What each mark is coloured, corrected exactly as `snow_colour` corrects snow: divided by what the slot's
// texture already is, so the number here is the colour that lands rather than a tint over whatever art
// arrives. Slots 8 to 10 have none yet and load as generated grey, so without this a worn path is a grey
// path - visible, and wrong in a way that reads as a bug rather than as unfinished art.
uniform vec3 mark_scorched_colour : source_color = vec3(0.10, 0.085, 0.08);
uniform vec3 mark_trodden_colour : source_color = vec3(0.34, 0.26, 0.18);
uniform vec3 mark_corrupted_colour : source_color = vec3(0.27, 0.25, 0.29);

// What breaks the black of a scar up: earth where the fire left little soot, and pale ash in the hollows.
uniform vec3 scorched_earth_colour : source_color = vec3(0.27, 0.195, 0.135);
uniform vec3 scorched_ash_colour : source_color = vec3(0.30, 0.285, 0.27);

// The share of the noise under which soot covers the earth. Lower shows more brown.
uniform float scorched_earth_from : hint_range(0.0, 1.0) = 0.5;
uniform float scorched_ash_strength : hint_range(0.0, 1.0) = 0.35;

// The second mark texture, laid out like `ground_marks`. Red is the Withering's rot; the rest is free.
uniform sampler2D ground_marks_2 : filter_linear, repeat_enable, hint_default_transparent;

// The rot is alive: it flows slowly across the ground and swells in waves, so a player sees it is not mud.
uniform float corruption_flow_metres_per_second = 0.15;
uniform float corruption_pulse_seconds = 5.0;

// How much a hard-worn path thins the snow lying on it. Lower than a fresh track cuts, because this is snow
// settling less on packed ground rather than snow being pushed aside - but it is what makes a used route
// legible across a white field from further than any print can be resolved.
uniform float ground_marks_worn_snow : hint_range(0.0, 1.0) = 0.6;

// When each square metre caught fire, from `GroundFireTexture`. Burning ground chars on the grass's clock and
// curve, so it is already black when the scar replaces its fire record. Nearest, because times do not blend.
uniform sampler2D ground_fire : filter_nearest, repeat_enable, hint_default_transparent;

// Embers glowing through the char while the ground burns, cooling once it is out. The fade has to end
// before `ClientGroundFire.KeptAfterOutSeconds` drops the record.
uniform vec3 ember_colour : source_color = vec3(1.0, 0.3, 0.04);
uniform float ember_energy : hint_range(0.0, 16.0) = 1.6;
uniform float ember_cool_seconds : hint_range(0.1, 5.0) = 2.0;

group_uniforms;

global uniform float ground_fire_clock;
global uniform float ground_fire_burn_seconds;

group_uniforms GroundTracks;

// How deeply the ground near the camera has been pressed in: sixteen texels to the metre, over 64 m.
//
// **A second texture because a print needs a shape.** `ground_marks` above is one texel per square metre,
// which is right for "how worn is this ground" and cannot express an outline at all. Print shape is legible
// from a few metres and gone by thirty, so this covers only what is near rather than the whole streamed view -
// which is what keeps a sixteenth-metre grid down to one megabyte.
//
// Toroidal like `ground_marks`, but with a consequence that one does not have: the window is *smaller* than
// the view, so ground outside it aliases onto ground inside it. `ground_disturb_radius` is what stops that
// being visible, and it is the distance ramp the detail deserves anyway.
//
// `hint_default_transparent` for the reason `ground_marks` gives, and here it matters more: white would be
// every metre of ground pressed to its deepest, everywhere, for ever.
uniform sampler2D ground_disturb : filter_linear, repeat_enable, hint_default_transparent;

// Where the window sits on the ground plane, in world metres.
uniform vec2 ground_disturb_centre = vec2(0.0);

// What world position is measured from before it is turned into a UV. Purely a floating-point measure, with
// no visual intent - the same problem `slot_uv_origin` exists for, one step further along. `world / 64`
// reaches 2000 at the edge of a 128 km world, where a float holds about four values per texel of this grid
// and a print bands. This moves in whole spans, so it lands on exactly the same texels.
uniform vec2 ground_disturb_origin = vec2(0.0);

// Metres the window spans before it repeats, and metres per texel of it.
uniform float ground_disturb_extent = 64.0;
uniform float ground_disturb_texel = 0.0625;

// How far from the centre this may be trusted. Past it the wrap would show through, so it fades out first.
uniform float ground_disturb_radius = 26.0;

// How deep a full-strength print is, in metres. Read as a slope rather than drawn, so it is the depth the
// lighting implies rather than a displacement of anything - see `GroundDisturbanceTexture`.
uniform float ground_disturb_relief : hint_range(0.0, 0.3) = 0.06;

group_uniforms;

group_uniforms Weather;

// Driven by WeatherState from the server's WeatherSMSG, as globals rather than material parameters so that
// water, foliage and anything else added later reads the same numbers rather than its own copy.
global uniform float weather_wetness;
// How hard rain is falling right now, 0 to 1. Drives the rings in standing water.
global uniform float weather_rain;
#include "res://Game/World/Shader/weather_snow.gdshaderinc"
#include "res://Game/World/Shader/rain_rings.gdshaderinc"

// How dark wet ground goes. Real ground darkens because water fills the pores and light stops scattering back
// out; 0.72 is about right for soil and generous for rock, which matters less than it having one value.
uniform float wetness_darkening : hint_range(0.3, 1.0) = 0.72;

// Puddles: metres between them, and how readily they form once the ground is soaked.
uniform float puddle_metres : hint_range(0.5, 20.0) = 5.5;
uniform float puddle_cover : hint_range(0.0, 1.0) = 0.42;

// How deep the outline is lobed, and how wide the lobes are.
uniform float puddle_lobes : hint_range(0.0, 1.0) = 0.34;
uniform float puddle_lobe_metres : hint_range(0.2, 5.0) = 1.5;

// How far paving stones stand out of the water. Zero drowns them all.
uniform float puddle_stones : hint_range(0.0, 2.0) = 0.32;

// What their water does to the ground seen through it, at the rim and where it is deepest.
uniform vec3 puddle_shallow_tint : source_color = vec3(0.78, 0.82, 0.84);
uniform vec3 puddle_deep_tint : source_color = vec3(0.5, 0.57, 0.61);

// How much of the sky they mirror, looked at from above and along the ground. Far more than real water does from
// above, or nothing would show from as steep as the camera looks.
uniform float puddle_mirror_steep : hint_range(0.0, 1.0) = 0.1;
uniform float puddle_mirror_flat : hint_range(0.0, 1.0) = 0.5;
uniform vec3 puddle_sky_tint : source_color = vec3(0.86, 0.95, 1.0);
uniform float puddle_roughness : hint_range(0.0, 1.0) = 0.06;

// How far the water lies below the ground, which is how much of the bank behind it shows.
uniform float puddle_bank_metres : hint_range(0.0, 0.5) = 0.05;

// The rings of raindrops: their colour, how strongly they are drawn and how far they tilt the water.
uniform vec3 puddle_ring_colour : source_color = vec3(0.86, 0.91, 0.94);
uniform float puddle_ring_strength : hint_range(0.0, 1.0) = 0.4;
uniform float puddle_ring_tilt : hint_range(0.0, 1.0) = 0.3;

// The colour fresh snow is corrected to, matching the palette's own SNOW so that weather snow and the snow the
// generator placed do not read as two different materials.
uniform vec3 snow_colour : source_color = vec3(0.92, 0.94, 0.96);

// Above this, snow does not lie however hard it falls.
uniform float snow_melt_celsius : hint_range(-20.0, 20.0) = 1.0;

group_uniforms;

group_uniforms Grass;

// What the decorative grass field is, as a per-channel correction on the ground it grows out of.
//
// The colour a field of tufts averages to, divided by the colour the GRASS slot averages to on its own.
// Applied where the geometry has thinned out, so the ground carries the field's colour past where the field
// itself stops - see the block at the bottom of terrain_surface for why an edge that loses its blades is far
// less visible than one that changes colour.
//
// A correction and not a colour, which is exactly what `correction` above is and for the same reason: a
// multiply moves the average of the ground while leaving its own variation intact, where a mix toward a
// constant would flatten a hundred metres of terrain to one flat green.
//
// **A cross-file coupling, and there is no way for it not to be one.** The numerator is authored in grass.tres
// (`color`, `color2`) and in TerrainGrass (`Density`, `Height`); the denominator is BlockAppearance's GRASS
// palette entry; none of the three knows this exists.
//
// **What the target actually is: the composite, not the tufts.** Near the player the eye gets tufts *and* the
// ground between them; out here it gets ground alone. So the two match when the correction takes bare ground
// to `f * tuft + (1 - f) * ground` for the fraction `f` the field covers - not to the tuft colour, which is
// where the first value came from and why it was too dark. In linear light, with the tuft field averaging
// (0.0049, 0.0433, 0.0023) and the GRASS palette entry (0.0637, 0.1708, 0.0300), `f = 0.5` gives
// (0.54, 0.63, 0.54), which is this default in sRGB. Redo that line for another coverage: `f = 0.75` would
// want about (0.59, 0.69, 0.59) and the old `f = 0.85` is where (0.43, 0.62, 0.35) came from.
//
// Half is what TerrainGrass's own `Density` remarks claim for the present field.
//
// **Not yet judged by eye at this value.** The arithmetic above is a starting point and the horizon is the
// authority; `Dev/TerrainTestbed` shows it without a login and a meadow. It is also the knob to reach for if
// the ground now reads too dark *near* the player, since the correction no longer fades in with distance.
//
// **White is the off switch**, since a correction of one changes nothing.
uniform vec3 grass_field_correction : source_color = vec3(0.76, 0.81, 0.76);

// The field's own large-scale colour variation, so the corrected ground carries it too.
//
// **The one frequency that survives the distance, and leaving it out is what made the horizon flat.** A metre
// of ground about a hundred metres out is three or four pixels tall on a 1080p viewport at this camera's
// pitch, so everything finer than about half a metre is at Nyquist and mips to its own average - a correction
// that is one flat colour over the whole far field therefore *is* one flat colour. The blades do not look flat
// out there because `grass.gdshader` varies them over twenty metres, which is a hundred pixels at the same
// distance.
//
// These three mirror `grass.tres`: `color`, `color2`, and a seamless `NoiseTexture2D` over a default
// `FastNoiseLite`. Copied rather than shared because a material cannot reference another material's
// sub-resource - so `GrassCanopyTest` pins them against the values the blades actually use.
uniform vec3 grass_canopy_tip : source_color = vec3(0.2415, 0.6713, 0.2757);
uniform vec3 grass_canopy_root : source_color = vec3(0.2643, 0.2847, 0.0447);
uniform sampler2D grass_canopy_noise : repeat_enable;
uniform float grass_canopy_noise_scale : hint_range(1.0, 200.0) = 20.0;

group_uniforms;

varying vec3 v_world_pos;
varying vec3 v_world_normal;

// The sixteen slot weights, as the four RGBA8 attributes they are packed into.
//
// Forwarded explicitly because CUSTOM0..CUSTOM3 exist only in the vertex stage - unlike COLOR, which is
// available in both and needs none of this.
varying vec4 v_weights_low;
varying vec4 v_weights_high;
varying vec4 v_weights_low2;
varying vec4 v_weights_high2;

struct TerrainSurface {
	vec3 albedo;
	float roughness;

	/// The shaded normal, in world space. The caller converts it, because which space it wants depends on where
	/// it is putting it.
	vec3 world_normal;

	float ao;

	vec3 emission;

	// Everything below is for the debug shader. It is computed anyway on the way to the albedo, so carrying it
	// out costs registers in a shader that is already register-bound and nothing at all in the shipping one,
	// where it is dead and removed.
	vec3 tint;
	vec3 axis_blend;
	float slope;
	int slot0;
	int slot1;
	float slot0_share;

	// The blended height, which is what the boundary between two materials was actually decided by.
	float height;

	// How much lying snow and standing water ended up on this pixel.
	float snow;
	float wetness;

	// How much of this pixel mirrors like metal, which is how a puddle shows the sky.
	float mirror;
};

// THE VERTEX STAGE IS NOT HERE, AND CANNOT BE.
//
// Godot permits a varying to be assigned only inside vertex() itself; a helper called from it is rejected
// outright, and a macro expanded into it takes the preprocessor down with it. So each shader repeats these
// four lines, and they are the only thing the two do not share:
//
//     v_world_pos = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
//     v_world_normal = normalize(MODEL_NORMAL_MATRIX * NORMAL);
//     v_weights_low = CUSTOM0;
//     v_weights_high = CUSTOM1;
//     v_weights_low2 = CUSTOM2;
//     v_weights_high2 = CUSTOM3;
//
// v_world_normal is the geometric normal and is kept separately from NORMAL, because the triplanar projection
// has to be chosen from the surface's actual orientation rather than from whatever a normal map later
// perturbs it into.

// One slot, projected on up to three planes and summed.
//
// The derivatives arrive already computed, in world metres, from the caller. That is a correctness requirement
// and not an optimisation: an implicit texture fetch inside non-uniform control flow has undefined derivatives
// per the spec, and the branches below are the definition of non-uniform. In practice the mip level goes wrong
// exactly along the line where a branch flips - which is the material boundary, the one place anyone is
// looking.
struct SlotSample {
	vec3 albedo;
	float height;

	// World space already: the reorientation below has to happen per projection axis, so it cannot be deferred
	// until after the two slots are blended.
	vec3 normal;

	float roughness;
	float ao;
};

// One value per texel of a textureGather footprint, blended as a linear filter would.
float terrain_bilinear(vec4 gathered, vec2 f) {
	// textureGather order: (0,1), (1,1), (1,0), (0,0) of the footprint.
	return mix(mix(gathered.w, gathered.z, f.x), mix(gathered.x, gathered.y, f.x), f.y);
}

// A palette colour in the space the textures were averaged in. See tint_is_srgb.
vec3 terrain_linear(vec3 colour) {
	return tint_is_srgb
		? mix(colour / 12.92, pow((colour + vec3(0.055)) / 1.055, vec3(2.4)), step(vec3(0.04045), colour))
		: colour;
}

// A slot's own palette colour, or its texture's own colour for a slot no material uses.
vec3 terrain_slot_colour(int slot) {
	return slot_palette[slot].x < 0.0 ? slot_reference_tint[slot] : terrain_linear(slot_palette[slot]);
}

float terrain_hash(vec2 p) {
	vec3 p3 = fract(vec3(p.xyx) * 0.1031);
	p3 += dot(p3, p3.yzx + 33.33);
	return fract((p3.x + p3.y) * p3.z);
}

float terrain_value_noise(vec2 p) {
	vec2 i = floor(p);
	vec2 f = fract(p);
	vec2 u = f * f * (3.0 - 2.0 * f);
	return mix(
		mix(terrain_hash(i), terrain_hash(i + vec2(1.0, 0.0)), u.x),
		mix(terrain_hash(i + vec2(0.0, 1.0)), terrain_hash(i + vec2(1.0, 1.0)), u.x),
		u.y);
}

// Gradient noise (x, about -0.5 to 0.5) and its slope (yz). Unlike a texture it stays smooth however close the
// camera comes, so an outline cut from it is round.
vec3 terrain_rolling_noise(vec2 p) {
	vec2 i = floor(p);
	vec2 f = fract(p);
	vec2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
	vec2 du = 30.0 * f * f * (f * (f - 2.0) + 1.0);

	float angle_a = 6.28318 * terrain_hash(i);
	float angle_b = 6.28318 * terrain_hash(i + vec2(1.0, 0.0));
	float angle_c = 6.28318 * terrain_hash(i + vec2(0.0, 1.0));
	float angle_d = 6.28318 * terrain_hash(i + vec2(1.0, 1.0));
	vec2 ga = vec2(cos(angle_a), sin(angle_a));
	vec2 gb = vec2(cos(angle_b), sin(angle_b));
	vec2 gc = vec2(cos(angle_c), sin(angle_c));
	vec2 gd = vec2(cos(angle_d), sin(angle_d));

	float va = dot(ga, f);
	float vb = dot(gb, f - vec2(1.0, 0.0));
	float vc = dot(gc, f - vec2(0.0, 1.0));
	float vd = dot(gd, f - vec2(1.0, 1.0));
	float k = va - vb - vc + vd;

	return vec3(
		va + u.x * (vb - va) + u.y * (vc - va) + u.x * u.y * k,
		ga + u.x * (gb - ga) + u.y * (gc - ga) + u.x * u.y * (ga - gb - gc + gd)
			+ du * (u.yx * k + vec2(vb, vc) - va));
}

// How low the ground lies where puddles gather (x) and its slope per metre (yz). Round hollows of different depths, one
// to a cell, run together where they meet; a finer roll gives them their lobes, their holes and the drops beside them.
vec3 terrain_basin(vec2 world_xz) {
	const float REACH = 0.8;

	vec2 p = world_xz / puddle_metres;
	vec2 cell = floor(p - 0.5);
	vec3 basin = vec3(0.0);

	// A hollow's middle keeps away from the edge of its cell, so the four nearest cells hold all that reach here.
	for (int i = 0; i < 4; i++) {
		vec2 at = cell + vec2(float(i % 2), float(i / 2));
		vec2 away = p - at - 0.3 - 0.4 * vec2(terrain_hash(at), terrain_hash(at + 57.0));
		float inside = max(1.0 - dot(away, away) / (REACH * REACH), 0.0);
		float depth = mix(0.35, 1.0, terrain_hash(at + 113.0));
		basin += depth * vec3(inside * inside, -4.0 * inside * away / (REACH * REACH * puddle_metres));
	}

	vec3 lobes = terrain_rolling_noise(world_xz / puddle_lobe_metres);
	return basin + puddle_lobes * vec3(lobes.x, lobes.yz / puddle_lobe_metres);
}

// How charred burning ground is (x) and how hot its embers are (y), 0 to 1 each. Blended across texels by
// hand, because times do not blend, so the edge still matches the scar's linear one.
vec2 terrain_fire(vec2 world_xz) {
	vec2 size = vec2(textureSize(ground_fire, 0));
	vec2 texel = world_xz / max(ground_marks_extent, 0.001) * size - 0.5;
	vec2 base = floor(texel);
	vec2 f = texel - base;
	vec2 uv = (base + 1.0) / size;

	vec4 ignited = textureGather(ground_fire, uv, 0);
	vec4 recorded = step(0.001, ignited);
	if (dot(recorded, vec4(1.0)) == 0.0) {
		return vec2(0.0);
	}

	vec4 out_at = textureGather(ground_fire, uv, 1);
	vec4 burn = clamp((ground_fire_clock - ignited) / max(ground_fire_burn_seconds, 0.001), 0.0, 1.0);
	vec4 cooled = step(0.001, out_at) * smoothstep(0.0, ember_cool_seconds, ground_fire_clock - out_at);

	vec4 charred = recorded * smoothstep(0.1, 0.8, burn);
	vec4 hot = recorded * smoothstep(0.05, 0.4, burn) * (1.0 - 0.6 * smoothstep(0.6, 1.0, burn)) * (1.0 - cooled);

	return vec2(terrain_bilinear(charred, f), terrain_bilinear(hot, f));
}

// Sparse glowing specks in the char, where two noises happen to peak together.
float terrain_embers(vec2 world_xz) {
	vec2 at = world_xz * 8.1;
	float specks = terrain_value_noise(at) * terrain_value_noise(world_xz * 17.3 + 3.1);

	// Each speck flickers on its own random curve, so no wave of light rolls across the ground. A speck
	// forms around a lattice point of the coarser noise, so the cell centred on that point holds all of it.
	float speck = terrain_hash(floor(at + 0.5));
	float flicker = 0.55 + 0.45 * terrain_value_noise(vec2(ground_fire_clock * 4.0, speck * 251.0));

	// A hard edge, widened only by a pixel's footprint so distant specks do not shimmer.
	float edge = max(fwidth(specks), 0.01);
	return smoothstep(0.5 - edge, 0.5 + edge, specks) * flicker;
}

// One slot sampled at a position measured from its own `slot_uv_origin`, for a caller that moves the pattern.
SlotSample terrain_sample_slot_at(int slot, vec3 from_origin, vec3 geometric, vec3 ddx, vec3 ddy, vec3 blend) {
	float inv_scale = 1.0 / max(slot_uv_scale[slot], 0.0001);

	vec3 p = from_origin * inv_scale;
	vec3 px = ddx * inv_scale;
	vec3 py = ddy * inv_scale;

	float layer = float(slot);

	SlotSample result;
	result.albedo = vec3(0.0);
	result.height = 0.0;
	result.roughness = 0.0;
	result.ao = 0.0;

	vec3 normal = vec3(0.0);

	// WHITEOUT BLENDING.
	//
	// Three projections each give a tangent normal in their own plane, and they cannot simply be averaged -
	// they do not share a tangent frame. Whiteout adds each one's xy to the geometric normal's two matching
	// components and keeps the sign of the third, which reorients it into world space without needing the mesh
	// to carry tangents. Which is just as well, because this mesh has none: surface nets writes positions,
	// normals, a tint and the slot weights, so NORMAL_MAP is not available to us at any price.
	if (blend.y > TERRAIN_AXIS_EPSILON) {
		vec4 colour = textureGrad(albedo_height, vec3(p.xz, layer), px.xz, py.xz);
		vec4 maps = textureGrad(normal_rough_ao, vec3(p.xz, layer), px.xz, py.xz);

		result.albedo += blend.y * colour.rgb;
		result.height += blend.y * colour.a;
		result.roughness += blend.y * maps.b;
		result.ao += blend.y * maps.a;

		vec2 tangent = (maps.rg * 2.0 - 1.0) * normal_strength;
		normal += blend.y * vec3(tangent.x + geometric.x, geometric.y, tangent.y + geometric.z);
	}

	if (blend.x > TERRAIN_AXIS_EPSILON) {
		vec4 colour = textureGrad(albedo_height, vec3(p.zy, layer), px.zy, py.zy);
		vec4 maps = textureGrad(normal_rough_ao, vec3(p.zy, layer), px.zy, py.zy);

		result.albedo += blend.x * colour.rgb;
		result.height += blend.x * colour.a;
		result.roughness += blend.x * maps.b;
		result.ao += blend.x * maps.a;

		vec2 tangent = (maps.rg * 2.0 - 1.0) * normal_strength;
		normal += blend.x * vec3(geometric.x, tangent.y + geometric.y, tangent.x + geometric.z);
	}

	if (blend.z > TERRAIN_AXIS_EPSILON) {
		vec4 colour = textureGrad(albedo_height, vec3(p.xy, layer), px.xy, py.xy);
		vec4 maps = textureGrad(normal_rough_ao, vec3(p.xy, layer), px.xy, py.xy);

		result.albedo += blend.z * colour.rgb;
		result.height += blend.z * colour.a;
		result.roughness += blend.z * maps.b;
		result.ao += blend.z * maps.a;

		vec2 tangent = (maps.rg * 2.0 - 1.0) * normal_strength;
		normal += blend.z * vec3(tangent.x + geometric.x, tangent.y + geometric.y, geometric.z);
	}

	result.normal = normalize(normal);

	return result;
}

SlotSample terrain_sample_slot(int slot, vec3 geometric, vec3 ddx, vec3 ddy, vec3 blend) {
	return terrain_sample_slot_at(slot, v_world_pos - slot_uv_origin[slot], geometric, ddx, ddy, blend);
}

// The creep sampled twice, the second turned a quarter and shifted, and blended by a broad noise, so its pattern
// does not repeat in a grid. A quarter turn keeps whole tiles whole, so the pattern does not jump when
// `slot_uv_origin` moves.
SlotSample terrain_sample_creep(vec3 geometric, vec3 ddx, vec3 ddy, vec3 blend) {
	int slot = TERRAIN_SLOT_CORRUPTED;
	vec3 from_origin = v_world_pos - slot_uv_origin[slot];
	SlotSample first = terrain_sample_slot_at(slot, from_origin, geometric, ddx, ddy, blend);

	vec3 turned = vec3(from_origin.z, from_origin.y, -from_origin.x) + vec3(3.1, 0.0, 5.3);
	SlotSample second = terrain_sample_slot_at(
		slot, turned, geometric, vec3(ddx.z, ddx.y, -ddx.x), vec3(ddy.z, ddy.y, -ddy.x), blend);

	float share = smoothstep(0.3, 0.7, texture(grass_canopy_noise, v_world_pos.xz / 13.0).r);

	SlotSample mixed;
	mixed.albedo = mix(first.albedo, second.albedo, share);
	mixed.height = mix(first.height, second.height, share);
	mixed.normal = normalize(mix(first.normal, second.normal, share));
	mixed.roughness = mix(first.roughness, second.roughness, share);
	mixed.ao = mix(first.ao, second.ao, share);
	return mixed;
}

// Burnt ground: the soil itself, under soot that is thin in some places and thick in others. A healing scar loses
// its soot first, so it turns brown before it turns green, and its rim is brown for the same reason.
SlotSample terrain_sample_burnt(float level, vec3 geometric, vec3 ddx, vec3 ddy, vec3 blend) {
	SlotSample burnt = terrain_sample_slot(TERRAIN_SLOT_SOIL, geometric, ddx, ddy, blend);
	vec3 grain = burnt.albedo / max(slot_reference_tint[TERRAIN_SLOT_SOIL], vec3(0.0001));
	float relief = burnt.height - 0.5;

	// Three sizes, so no patch has the size of its neighbour: stretches of ground, patches on them, frayed edges.
	float stretches = texture(grass_canopy_noise, v_world_pos.xz / 47.0 + 0.71).r;
	float patches = texture(grass_canopy_noise, v_world_pos.xz / 13.0).r;
	float flecks = texture(grass_canopy_noise, v_world_pos.xz / 6.7 + 0.37).r;

	float washed = (1.0 - level) * 0.4;
	float bare = smoothstep(scorched_earth_from, scorched_earth_from + 0.26,
		stretches * 0.4 + patches * 0.4 + flecks * 0.2 + relief * 0.35 + washed);
	float ash = smoothstep(0.48, 0.78, (1.0 - stretches) * 0.5 + flecks * 0.5 - relief * 0.4) * scorched_ash_strength;

	vec3 soot = mix(mark_scorched_colour, scorched_ash_colour, ash);
	burnt.albedo = mix(soot, scorched_earth_colour, bare) * grain;
	return burnt;
}

// How strongly the Withering covers this metre, 0 to 1. The server's levels come one per metre; fine noise breaks
// that grid, and the steep ramp gives the creep a hard edge rather than a fog.
float terrain_corruption(vec2 world_xz) {
	float level = texture(ground_marks_2, world_xz / max(ground_marks_extent, 0.001)).r * ground_marks_strength;
	if (level <= TERRAIN_WEIGHT_EPSILON) {
		return 0.0;
	}

	float wobble = texture(grass_canopy_noise, world_xz / 1.7).r - 0.5;
	return smoothstep(0.2, 0.5, level + wobble * 0.3);
}

// Moves the creep: two layers of noise sliding against each other darken it in drifting streaks, and a wave of
// swelling runs through it, wetter and brighter at its crest.
void terrain_creep_alive(vec2 world_xz, inout vec3 albedo, inout float roughness) {
	float drift = TIME * corruption_flow_metres_per_second;
	float streak_a = texture(grass_canopy_noise, (world_xz + vec2(drift, drift * 0.4)) / 9.0).r;
	float streak_b = texture(grass_canopy_noise, (world_xz - vec2(drift * 0.6, drift)) / 6.5).r;
	float streaks = smoothstep(0.15, 0.85, streak_a * streak_b * 2.0);

	float phase = texture(grass_canopy_noise, world_xz / 23.0).r * TAU;
	float swell = 0.5 + 0.5 * sin(TIME * TAU / max(corruption_pulse_seconds, 0.1) + phase * 3.0);

	// Broad light and dark patches tens of metres across, the scale at which a repeat is easiest to see.
	float patches = texture(grass_canopy_noise, world_xz / 41.0).r;

	albedo *= mix(0.85, 1.1, streaks) * mix(0.92, 1.15, swell * swell) * mix(0.82, 1.12, patches);
	roughness = mix(roughness, 0.15, 0.6 * swell);
}


// The tint is passed in rather than read from COLOR here, because Godot exposes a stage's built-ins only
// inside that stage's own function - a helper called from fragment() cannot see COLOR at all, the same
// restriction that keeps the vertex assignments out of this file. Alpha carries the slot the tint's material is
// drawn from - see BlockAppearance.TintOf.
TerrainSurface terrain_surface(vec4 vertex_colour, vec3 eye) {
	vec3 tint = vertex_colour.rgb;
	float tint_slot = vertex_colour.a * 15.0;

	TerrainSurface surface;

	vec3 normal = normalize(v_world_normal);

	// Zero on flat ground, one on a vertical face.
	surface.slope = 1.0 - abs(normal.y);

	vec3 blend = pow(abs(normal), vec3(triplanar_sharpness));
	blend /= max(blend.x + blend.y + blend.z, 0.0001);
	surface.axis_blend = blend;

	// Hoisted above every branch below, which is the whole point of them - see terrain_sample_slot.
	vec3 ddx = dFdx(v_world_pos);
	vec3 ddy = dFdy(v_world_pos);

	float weights[16];
	weights[0] = v_weights_low.r;
	weights[1] = v_weights_low.g;
	weights[2] = v_weights_low.b;
	weights[3] = v_weights_low.a;
	weights[4] = v_weights_high.r;
	weights[5] = v_weights_high.g;
	weights[6] = v_weights_high.b;
	weights[7] = v_weights_high.a;
	weights[8] = v_weights_low2.r;
	weights[9] = v_weights_low2.g;
	weights[10] = v_weights_low2.b;
	weights[11] = v_weights_low2.a;
	weights[12] = v_weights_high2.r;
	weights[13] = v_weights_high2.g;
	weights[14] = v_weights_high2.b;
	weights[15] = v_weights_high2.a;

	// SLOPE REWEIGHTS THE SPLAT RATHER THAN OVERLAYING A LAYER.
	//
	// The generator already caps steep ground with bare rock, so a cliff layer composited on top would apply
	// twice where it is right and still leave grass clinging to an eighty-degree wall where the generator's own
	// threshold was coarser than a pixel. Moving weight instead composes with what the data already says: the
	// cliff face that was rock stays rock, and the one that was grass stops being it.
	//
	// Only loose cover moves. Rock is already where it is going, and snow that the generator placed is a
	// snowfield rather than something gravity pulls off a wall.
	float cliff = smoothstep(cliff_start, cliff_end, surface.slope);

	if (cliff > 0.0) {
		float shed = 0.0;

		for (int i = 1; i <= 4; i++) {
			float loose = weights[i] * cliff;

			weights[i] -= loose;
			shed += loose;
		}

		weights[TERRAIN_SLOT_ROCK] += shed;
	}

	// The two heaviest slots, and only those two get sampled.
	//
	// A weight-culled loop over all sixteen would be cheaper on a typical pixel and unbounded on the worst one -
	// three axes by sixteen slots is forty-eight fetches at exactly the corners where the frame is already
	// slowest. This is a fixed cost with no texture fetch inside data-dependent control flow, and the slots it
	// discards are ones a height blend would have crushed to nothing anyway.
	//
	// This is also why widening the palette from eight slots to sixteen cost no per-pixel texture bandwidth at
	// all: the search below grew by eight integer compares and the number of fetches did not move.
	int slot0 = 0;
	int slot1 = 0;
	float best0 = -1.0;
	float best1 = -1.0;

	for (int i = 0; i < 16; i++) {
		float w = weights[i];

		if (w > best0) {
			slot1 = slot0;
			best1 = best0;
			slot0 = i;
			best0 = w;
		} else if (w > best1) {
			slot1 = i;
			best1 = w;
		}
	}

	surface.slot0 = slot0;
	surface.slot1 = slot1;

	// Renormalised over the pair. The runner-up fades out rather than being cut off, so the frame where two
	// slots swap rank is not the frame the ground changes material.
	float pair = max(best0 + best1, 0.0001);
	float share0 = best0 / pair;
	float share1 = 1.0 - share0;

	SlotSample sample0 = terrain_sample_slot(slot0, normal, ddx, ddy, blend);

	SlotSample sample1;
	sample1.albedo = vec3(0.0);
	sample1.height = 0.0;
	sample1.normal = normal;
	sample1.roughness = 1.0;
	sample1.ao = 1.0;

	bool has_second = best1 > TERRAIN_WEIGHT_EPSILON;

	if (has_second) {
		sample1 = terrain_sample_slot(slot1, normal, ddx, ddy, blend);
	}

	// HEIGHT BLENDING.
	//
	// A linear cross-fade between two ground materials always looks like what it is: a fade. What real ground
	// does at a boundary is interlock - grass survives in the cracks between stones long after it has lost the
	// tops of them - so the mixing is decided by each material's own height map rather than by distance.
	//
	// Both heights are offset by the slot's weight, so the vertex data still says which material is mostly here
	// and the height map only decides where within the transition each one wins. Then everything within
	// height_blend_range of the taller is kept, which is what makes the edge crisp without making it a step.
	float height0 = sample0.height * slot_height_contrast[slot0] + share0;
	float height1 = sample1.height * slot_height_contrast[slot1] + share1;

	float cutoff = max(height0, height1) - height_blend_range;

	float above0 = max(height0 - cutoff, 0.0);
	float above1 = has_second ? max(height1 - cutoff, 0.0) : 0.0;

	float above = max(above0 + above1, 0.0001);
	share0 = above0 / above;
	share1 = above1 / above;

	surface.slot0_share = share0;
	surface.height = share0 * sample0.height + share1 * sample1.height;

	surface.tint = tint;

	// Each sample is corrected against its own texture's mean, towards its own colour. The vertex tint is one
	// material's - so granite and basalt still differ on one rock texture - and it is applied only to the slot that
	// material is drawn from. Every other sample takes its slot's palette colour. Applied to whichever slot won the
	// pixel, the tint painted the soil showing through a rim of turf green and the turf on a patch of soil brown.
	vec3 colour0 = mix(terrain_slot_colour(slot0), terrain_linear(tint),
		1.0 - clamp(abs(tint_slot - float(slot0)), 0.0, 1.0));
	vec3 colour1 = mix(terrain_slot_colour(slot1), terrain_linear(tint),
		1.0 - clamp(abs(tint_slot - float(slot1)), 0.0, 1.0));

	vec3 correction0 = colour0 / max(slot_reference_tint[slot0], vec3(0.0001));
	vec3 correction1 = colour1 / max(slot_reference_tint[slot1], vec3(0.0001));

	vec3 albedo =
		share0 * sample0.albedo * mix(vec3(1.0), correction0, tint_strength) +
		share1 * sample1.albedo * mix(vec3(1.0), correction1, tint_strength);

	// THE CANOPY: ground that grass stands on is drawn as grass seen from above, everywhere and always.
	//
	// **Not ramped with distance, and that is the whole point.** A correction that fades in past some radius is
	// a ring, and a ring is the one thing the eye finds instantly - it was visible as "the grass grows in as you
	// walk at it", and it moved with the zoom because the radius did. Applying it uniformly means there is no
	// boundary to see, and it means the geometry above can thin as hard as the budget likes: what thinning
	// uncovers already looks like the field.
	//
	// It costs nothing up close, where the plants hide the ground anyway, and it is the entire appearance of the
	// field past the last plant - there is terrain to about 176 m and the fog does not finish closing until 220.
	//
	// Keyed on the grass weight *after* the cliff shed above, so a grassy slope too steep to grow a tuft on is
	// also too steep to be drawn like one - MinUpright and cliff_start are the same walkable-slope angle in two
	// metrics, so they agree by construction rather than by having been chosen to sit near each other.
	// DRY_GRASS is deliberately excluded, because TerrainGrass does not scatter on it either.
	//
	// Applied before the snow and wetness below, so the canopy still darkens in rain and is still buried by
	// snow rather than showing through it.
	//
	// The swing is `grass.gdshader`'s own second factor, divided by its mean so it varies the ground without
	// moving its average off the correction that was measured for it. Both halves matter: the correction alone
	// is flat, and the swing alone is the wrong colour.
	//
	// The share of grass this pixel *shows*, not the vertex's grass weight. The height blend lets grass win a
	// pixel outright on ground that is only partly turf, and weighted by the vertex that pixel got only part of
	// the correction - so the thin turf at a dirt patch's rim came out brighter than the field around it.
	float grassy = (slot0 == TERRAIN_SLOT_GRASS ? share0 : 0.0) + (slot1 == TERRAIN_SLOT_GRASS ? share1 : 0.0);

	float variation = texture(grass_canopy_noise, v_world_pos.xz / max(grass_canopy_noise_scale, 0.001)).r;

	vec3 swing = mix(grass_canopy_tip, grass_canopy_root, variation)
		/ max(mix(grass_canopy_tip, grass_canopy_root, 0.5), vec3(0.0001));

	albedo *= mix(vec3(1.0), grass_field_correction * swing, grassy);

	// Normals from the two slots are already in world space, so blending them is a plain interpolation. It is
	// only within one slot that the three projections needed reorienting first.
	vec3 world_normal = normalize(share0 * sample0.normal + share1 * sample1.normal);

	float ao = mix(1.0, share0 * sample0.ao + share1 * sample1.ao, ao_strength);

	// Rock, soil and grass, none of which are polished, so an absent roughness map means fully rough rather
	// than the zero it would otherwise read as. The material's own map narrows it from there.
	float roughness = clamp(share0 * sample0.roughness + share1 * sample1.roughness, 0.04, 1.0);

	// GROUND MARKS: what has lasted on this ground, as opposed to what it is made of.
	//
	// Sampled once for every channel at once, then composited against a remaining budget lowest channel first
	// - so two marks on one square metre share the surface rather than the louder one winning outright, and
	// the natural ground is what gives way first. That is the right thing to lose: a metre that is both burnt
	// and walked bare is not meaningfully grass any more.
	//
	// **Only the two strongest are drawn**, which is the same bargain the base blend already makes a few lines
	// up and for the same reason: a weight-culled loop over all of them would be cheaper on a typical pixel
	// and unbounded on the worst one. Clean ground - very nearly all of it - pays one texture fetch and
	// branches out before any of the rest.
	vec4 marks = texture(ground_marks, v_world_pos.xz / max(ground_marks_extent, 0.001))
		* ground_marks_strength;
	vec2 fire = terrain_fire(v_world_pos.xz);
	marks.r = max(marks.r, fire.x * ground_marks_strength);

	float corrupted = terrain_corruption(v_world_pos.xz);

	// Blood, the third channel, is not composited: `BloodStains` draws it as decals.
	float mark_levels[3] = { marks.r, marks.g, corrupted };
	int mark_slots[3] = { TERRAIN_SLOT_SCORCHED, TERRAIN_SLOT_TRODDEN, TERRAIN_SLOT_CORRUPTED };
	vec3 mark_colours[3] = { mark_scorched_colour, mark_trodden_colour, mark_corrupted_colour };

	if (max(max(mark_levels[0], mark_levels[1]), mark_levels[2]) > TERRAIN_WEIGHT_EPSILON) {
		float remaining = 1.0;

		for (int drawn = 0; drawn < 2; drawn++) {
			int strongest = -1;
			float strength = TERRAIN_WEIGHT_EPSILON;

			for (int i = 0; i < 3; i++) {
				if (mark_levels[i] > strength) {
					strongest = i;
					strength = mark_levels[i];
				}
			}

			if (strongest < 0) {
				break;
			}

			// Taken out of the budget rather than off the ground, so the second mark shares what the first left
			// and the three can never sum past one however heavily a metre is marked.
			float share = remaining * strength;
			remaining -= share;
			mark_levels[strongest] = 0.0;

			SlotSample mark;
			vec3 mark_albedo;
			if (mark_slots[strongest] == TERRAIN_SLOT_SCORCHED) {
				mark = terrain_sample_burnt(strength, normal, ddx, ddy, blend);
				mark_albedo = mark.albedo;
			} else {
				mark = mark_slots[strongest] == TERRAIN_SLOT_CORRUPTED
					? terrain_sample_creep(normal, ddx, ddy, blend)
					: terrain_sample_slot(mark_slots[strongest], normal, ddx, ddy, blend);

				// Corrected the way weather snow is: the texture's own colour divided out, so what lands is the
				// colour named above and not that colour multiplied by whatever grey the slot happens to be.
				mark_albedo = mark.albedo
					* (mark_colours[strongest] / max(slot_reference_tint[mark_slots[strongest]], vec3(0.0001)));
			}

			if (mark_slots[strongest] == TERRAIN_SLOT_CORRUPTED) {
				terrain_creep_alive(v_world_pos.xz, mark_albedo, mark.roughness);
			}

			albedo = mix(albedo, mark_albedo, share);
			world_normal = normalize(mix(world_normal, mark.normal, share));
			roughness = mix(roughness, mark.roughness, share);
			ao = mix(ao, mark.ao, share);
		}
	}

	// TRACKS: what walked here, pressed into the ground.
	//
	// Read here so the snow mask below can be broken by it, and applied to the normal after the snow has been
	// mixed in - a print in fresh snow is a dent in the snow, not a dent the snow then fills.
	//
	// Everything past `ground_disturb_radius` is the window wrapping rather than this ground's own history, so
	// the fade is correctness and not only a budget. It is also what bounds the cost: ground beyond that
	// radius - nearly all of what is drawn, since terrain reaches 176 m - pays a distance test and no fetch.
	float track_reach = max(ground_disturb_radius, 0.001);
	float track_near = 1.0 - smoothstep(
		track_reach * 0.7, track_reach, distance(v_world_pos.xz, ground_disturb_centre));

	vec2 track_uv = (v_world_pos.xz - ground_disturb_origin) / max(ground_disturb_extent, 0.001);
	float track = track_near > TERRAIN_WEIGHT_EPSILON
		? texture(ground_disturb, track_uv).r * track_near
		: 0.0;

	// SNOW: a layer on top, and deliberately not the same thing as slot 6.
	//
	// Slot 6 is snowpack the generator placed - it is what the ground there is made of, and it is there in
	// summer. This is weather, it arrives and leaves without the chunk being remeshed, and it lies on whatever
	// is underneath rather than replacing it. Conflating the two turns the whole world white the first time it
	// snows anywhere.
	//
	// It settles on what faces up, melts above a temperature, and fills hollows first - which is what the
	// height channel is doing in the mask.
	// The cliff band read backwards, so the snowline moves with the walkable slope - snow does not stick to a
	// cliff, and a cliff is what that angle now means.
	float settled = smoothstep(cliff_end, cliff_start, surface.slope) * max(world_normal.y, 0.0);
	float snow = weather_snow_cover(v_world_pos.y, snow_melt_celsius) * settled;

	// Deepening snow reaches the ridges last, so the mask leads in the crevices and catches up at full depth.
	snow = clamp(snow * (1.0 + (1.0 - surface.height)) - (1.0 - snow) * surface.height * 0.5, 0.0, 1.0);

	// Something went through it. None of these paints a material like the three marks above - they take lying
	// snow *away*, which is what a track in snow physically is. So they show only where there is snow to break
	// and cost nothing at all in summer.
	//
	// The strongest wins rather than the three summing, because they are three measurements of one thing:
	// ground the server recorded as broken open, a print pressed in near the camera, and a path worn hard
	// enough that less settles on it in the first place. That last one is what carries a route across a white
	// field from further away than any print can be resolved.
	float broken = max(marks.a, max(track, marks.g * ground_marks_worn_snow));

	snow *= 1.0 - broken * ground_marks_disturb_snow;

	if (snow > TERRAIN_WEIGHT_EPSILON) {
		SlotSample fresh = terrain_sample_slot(TERRAIN_SLOT_SNOW, normal, ddx, ddy, blend);

		// Corrected the same way the ground was, so weather snow and generator snow land on the same colour.
		vec3 fresh_albedo = fresh.albedo * (snow_colour / max(slot_reference_tint[TERRAIN_SLOT_SNOW], vec3(0.0001)));

		albedo = mix(albedo, fresh_albedo, snow);
		world_normal = normalize(mix(world_normal, fresh.normal, snow));
		roughness = mix(roughness, fresh.roughness, snow);

		// Snow buries small occlusion along with everything else.
		ao = mix(ao, 1.0, snow);
	}

	// The print itself, as a slope rather than as a displacement.
	//
	// Surface nets puts terrain vertices about a metre apart and Godot 4 exposes no tessellation, so moving
	// this mesh by a 25 cm print would move the wrong vertices. The gradient of the height field is the normal
	// of the surface it describes, and at the distance any of this is seen from that is what reads as pressed
	// in. The field is the same one a parallax march or a displaced shell would later read, so going further
	// costs nothing here and nothing at all on the server.
	if (track > TERRAIN_WEIGHT_EPSILON) {
		vec2 step_uv = vec2(ground_disturb_texel / max(ground_disturb_extent, 0.001), 0.0);

		float slope_x = texture(ground_disturb, track_uv + step_uv.xy).r
			- texture(ground_disturb, track_uv - step_uv.xy).r;
		float slope_z = texture(ground_disturb, track_uv + step_uv.yx).r
			- texture(ground_disturb, track_uv - step_uv.yx).r;

		// Metres of depth over metres of ground: the difference is in units of the full relief, across two
		// texels. A dip tilts its normal towards the rim, which is why this adds rather than subtracts.
		float run = 2.0 * max(ground_disturb_texel, 0.001);
		float rise = ground_disturb_relief * track_near;

		world_normal = normalize(world_normal + vec3(slope_x, 0.0, slope_z) * (rise / run));

		// A dent holds shadow, and that is most of what makes it read as one.
		ao = mix(ao, ao * 0.55, track);
	}

	// WETNESS: wet ground is darker, because water fills its pores and light stops scattering back out. Snow that is
	// lying takes precedence: it is the surface, and it is not wet.
	float wet = clamp(weather_wetness, 0.0, 1.0) * (1.0 - snow);
	float puddle = 0.0;
	float mirror = 0.0;

	if (wet > TERRAIN_WEIGHT_EPSILON) {
		albedo *= mix(1.0, wetness_darkening, wet);

		// PUDDLES: water rising in the hollows of a noise field. A slope lets it run off.
		vec3 basin = terrain_basin(v_world_pos.xz);
		float holds = share0 * TERRAIN_HOLDS_WATER[slot0] + share1 * TERRAIN_HOLDS_WATER[slot1];
		float risen = smoothstep(0.1, 1.0, wet) * holds;
		float level = basin.x - mix(1.15, 1.0 - puddle_cover, risen) - 6.0 * max(surface.slope - 0.008, 0.0);

		float pixel = max(length(ddx.xz), length(ddy.xz));

		// Paving stones are high enough to stand out of the water, until they are too small on screen to tell apart.
		float paved = (slot0 == TERRAIN_SLOT_COBBLESTONE ? share0 : 0.0)
			+ (slot1 == TERRAIN_SLOT_COBBLESTONE ? share1 : 0.0);
		float stones = puddle_stones * (1.0 - smoothstep(0.03, 0.08, pixel));
		float over = level - mix(0.02, stones, paved) * (surface.height - mix(0.5, 0.35, paved));

		// Metres to the nearest shore, near enough to draw lines of an even width along it.
		float steep = max(length(basin.yz), 0.15);
		float inland = over / steep;
		puddle = smoothstep(-0.5 * pixel, 0.5 * pixel, inland) * step(0.001, risen);

		// The soaked ground around it dips toward the water, and dries with it.
		float soaked = min(risen * 5.0, 1.0);
		vec2 downhill = basin.yz / steep;
		float dip = smoothstep(-0.35, 0.0, inland) * (1.0 - puddle) * (1.0 - paved) * soaked;
		vec3 ground = albedo;
		albedo *= mix(1.0, 0.72, smoothstep(-0.3, 0.0, level / steep) * soaked);
		world_normal = normalize(world_normal + vec3(downhill.x, 0.0, downhill.y) * 0.5 * dip);

		if (puddle > TERRAIN_WEIGHT_EPSILON) {
			vec3 rings = rain_rings(v_world_pos.xz, ground_fire_clock, clamp(weather_rain, 0.0, 1.0), pixel);
			vec3 toward_eye = normalize(eye - v_world_pos);

			// The water lies in a hole. Looking down into it, the bank on the far side shows above the water and
			// mirrors in it, and the one on the near side hides the water's edge.
			vec2 sunk = -toward_eye.xz / max(toward_eye.y, 0.35) * puddle_bank_metres * (1.0 - paved);
			float hidden = dot(-downhill, sunk);
			float reach = inland - hidden;
			float bank = (1.0 - smoothstep(-0.5 * pixel, 0.5 * pixel, reach)) * smoothstep(0.0, 0.01, hidden);
			float shade = (1.0 - smoothstep(0.0, 2.0 * max(hidden, 0.0) + pixel, reach)) * smoothstep(0.0, 0.04, hidden);
			float line = rings.z * puddle_ring_strength;

			// The ground through the water, darker the deeper it lies.
			float deep = smoothstep(0.0, 0.4, over);
			vec3 bed = ground * mix(puddle_shallow_tint, puddle_deep_tint, deep) * (1.0 - 0.5 * shade);

			// Clouds drawn into the reflection: they lie behind the surface and slide over it as the camera moves.
			vec3 bounce = reflect(-toward_eye, vec3(0.0, 1.0, 0.0));
			vec2 sky_at = v_world_pos.xz + bounce.xz / max(bounce.y, 0.2) * 9.0 + rings.xy * 0.4;
			float cloud = textureLod(grass_canopy_noise, sky_at / 70.0 + ground_fire_clock * 0.001, 3.0).r;
			float flat_on = pow(1.0 - clamp(toward_eye.y, 0.0, 1.0), 2.5);
			float shown = mix(puddle_mirror_steep, puddle_mirror_flat, flat_on)
				* mix(0.6, 1.6, smoothstep(0.38, 0.62, cloud)) * (1.0 - 0.8 * shade) * mix(mix(0.35, 0.9, paved), 1.0, deep);

			// Metal mirrors its own colour and shows no bed, so this much of it mirrors `shown` and leaves the bed.
			float bed_light = max(dot(bed, vec3(0.3, 0.6, 0.1)), 0.001);
			vec3 water = mix(bed + shown * puddle_sky_tint, puddle_ring_colour, line);
			mirror = puddle * shown / (shown + bed_light) * (1.0 - line) * (1.0 - bank);

			// The bank is the ground cut open: soaked, and darker toward the water.
			vec3 cut = ground * mix(0.8, 0.38, clamp(inland / max(hidden, 0.001), 0.0, 1.0));
			albedo = mix(albedo, mix(water, cut, bank), puddle);

			vec2 tilt = rings.xy * puddle_ring_tilt;
			world_normal = normalize(mix(world_normal, vec3(tilt.x, 1.0, tilt.y), puddle * (1.0 - bank)));
			roughness = mix(roughness, puddle_roughness, puddle * (1.0 - bank));
			ao = mix(ao, 1.0, puddle);
		}
	}

	surface.albedo = albedo;
	surface.world_normal = world_normal;
	surface.roughness = roughness;
	surface.ao = ao;
	surface.emission = fire.y > 0.0 ? ember_colour * ember_energy * fire.y * terrain_embers(v_world_pos.xz) : vec3(0.0);
	surface.snow = snow;
	surface.wetness = wet;
	surface.mirror = mirror;

	return surface;
}

