// A piece of rock, ice or metal that breaks out of the ground and sinks back, moved by [VfxEruption]. The same material
// is drawn on what is thrown, where [code]elapsed[/code] stays at its default.

shader_type spatial;
render_mode cull_back;

group_uniforms Color;
// The veins and the brightest edges.
uniform vec3 primary_color : source_color = vec3(1.0, 0.85, 0.6);
uniform vec3 secondary_color : source_color = vec3(0.55, 0.38, 0.22);
// The foot of the piece and what faces down.
uniform vec3 tertiary_color : source_color = vec3(0.22, 0.14, 0.08);
// Of the veins. The palette multiplies it.
uniform float emission = 1.0;
// How much darker the foot is. Little for what is thrown, which stands on nothing.
uniform float foot_shade : hint_range(0.0, 1.0) = 1.0;
// How different the hewn faces are from each other.
uniform float facet_contrast : hint_range(0.0, 1.0) = 0.12;
// A coarse grain over every face, in its shade and in how it catches the light.
uniform float grain : hint_range(0.0, 1.0) = 0.5;
uniform float grain_scale : hint_range(1.0, 60.0) = 22.0;
// Light of its own over the whole piece, as ice has.
uniform float body_glow : hint_range(0.0, 2.0) = 0.0;
// Brightens the outline, as light does that runs through ice.
uniform float rim : hint_range(0.0, 2.0) = 0.15;
uniform float rim_power : hint_range(0.5, 8.0) = 3.0;
uniform float rough : hint_range(0.0, 1.0) = 0.9;
uniform float shine : hint_range(0.0, 1.0) = 0.1;

group_uniforms Veins;
uniform float vein_amount : hint_range(0.0, 1.0) = 0.0;
uniform float vein_scale : hint_range(0.5, 20.0) = 4.0;
uniform float vein_width : hint_range(0.005, 0.3) = 0.05;
// How far up the piece they reach, 1 to the tip.
uniform float vein_height : hint_range(0.0, 1.0) = 1.0;
// How much of their light is gone when the piece starts to sink, as lava cools.
uniform float vein_cooling : hint_range(0.0, 1.0) = 0.0;

group_uniforms Animation;
uniform float elapsed = 1000.0;
uniform float rise_seconds = 0.16;
uniform float stand_seconds = 1000000.0;
uniform float sink_seconds = 0.4;
// How far it shoots over its height before it settles.
uniform float overshoot : hint_range(0.0, 0.5) = 0.12;

varying vec3 local;
varying flat float piece;
varying float age;

float hash(vec3 p) {
	p = fract(p * 0.3183099 + 0.1);
	p *= 17.0;
	return fract(p.x * p.y * p.z * (p.x + p.y + p.z));
}

float noise(vec3 p) {
	vec3 cell = floor(p);
	vec3 f = fract(p);
	f = f * f * (3.0 - 2.0 * f);
	return mix(
			mix(mix(hash(cell), hash(cell + vec3(1, 0, 0)), f.x), mix(hash(cell + vec3(0, 1, 0)), hash(cell + vec3(1, 1, 0)), f.x), f.y),
			mix(mix(hash(cell + vec3(0, 0, 1)), hash(cell + vec3(1, 0, 1)), f.x), mix(hash(cell + vec3(0, 1, 1)), hash(cell + vec3(1, 1, 1)), f.x), f.y),
			f.z);
}

void vertex() {
	local = VERTEX;
	piece = INSTANCE_CUSTOM.y;
	age = elapsed - INSTANCE_CUSTOM.x;
	float risen = clamp(age / rise_seconds, 0.0, 1.0);
	float settled = clamp((age - rise_seconds) / 0.18, 0.0, 1.0);
	float up = 1.0 - pow(1.0 - risen, 3.0);
	up += overshoot * risen * (1.0 - settled) * (1.0 - settled);
	float sunk = clamp((age - rise_seconds - stand_seconds) / sink_seconds, 0.0, 1.0);
	up *= 1.0 - sunk * sunk;
	// Its foot lies up to a metre under the ground, so all of it is gone.
	VERTEX.y += (up - 1.0) * 1.1;
	if (age < 0.0 || sunk >= 1.0) {
		VERTEX = vec3(0.0);
	}
}

void fragment() {
	vec3 face = normalize(cross(dFdx(local), dFdy(local)));
	float facet = hash(floor(face * 6.0 + 0.37) + piece * 13.0);
	float height = clamp(local.y, 0.0, 1.0);
	vec3 body = mix(secondary_color, tertiary_color, foot_shade * (1.0 - smoothstep(-0.1, 0.55, height)));
	body *= 1.0 + (facet - 0.5) * 2.0 * facet_contrast;
	body = mix(body, primary_color, 0.15 * smoothstep(0.5, 1.0, height));
	vec3 grain_at = local * grain_scale + piece * 11.0;
	float bump = noise(grain_at) * 0.65 + noise(grain_at * 2.3) * 0.35 - 0.5;
	body *= 1.0 + bump * grain * 0.55;

	vec3 at = local * vein_scale + piece * 37.0;
	float ridge = abs(noise(at) + 0.5 * noise(at * 2.1) - 0.75);
	float vein = (1.0 - smoothstep(vein_width * 0.35, vein_width, ridge)) * vein_amount;
	vein *= 1.0 - smoothstep(vein_height - 0.25, vein_height + 0.05, height);
	float cooled = vein_cooling * clamp((age - rise_seconds) / max(stand_seconds, 0.01), 0.0, 1.0);
	float edge = pow(1.0 - clamp(dot(NORMAL, VIEW), 0.0, 1.0), rim_power) * rim;

	// The slope of the grain over the screen tips the normal, which needs no texture and no tangents.
	vec3 across = dFdx(VERTEX);
	vec3 along = dFdy(VERTEX);
	vec3 slope = cross(along, NORMAL) * dFdx(bump) + cross(NORMAL, across) * dFdy(bump);
	float area = max(abs(dot(across, cross(along, NORMAL))), 0.0000001);
	NORMAL = normalize(NORMAL - sign(dot(across, cross(along, NORMAL))) * slope / area * grain * 0.04);

	ALBEDO = mix(body, primary_color, vein * 0.6);
	ROUGHNESS = rough;
	SPECULAR = shine;
	EMISSION = primary_color * (vein * emission * (1.0 - cooled) + edge) + body * body_glow;
}
