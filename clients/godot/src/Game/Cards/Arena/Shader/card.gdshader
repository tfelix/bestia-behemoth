shader_type spatial;
render_mode cull_back, diffuse_burley, specular_schlick_ggx;
// One side of a card in the arena. The face, the back and the rim are three materials of this shader, so that all of
// a card fades and burns away together.

uniform sampler2D face : source_color, filter_linear_mipmap_anisotropic, repeat_disable, hint_default_white;
uniform vec4 ink : source_color = vec4(1.0);
// The share of the picture that glows by itself: enough to read a card that lies in a shadow.
uniform float own_light : hint_range(0.0, 1.0) = 0.62;

instance uniform float exhausted = 0.0;
instance uniform vec4 flash : source_color = vec4(1.0, 1.0, 1.0, 0.0);
// 0 is whole, 1 is gone.
instance uniform float dissolve = 0.0;
instance uniform vec4 burn_colour : source_color = vec4(1.0, 0.45, 0.12, 1.0);

varying vec3 v_local;

float hash(vec2 p) {
	return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

float noise(vec2 p) {
	vec2 cell = floor(p);
	vec2 f = fract(p);
	f = f * f * (3.0 - 2.0 * f);
	return mix(mix(hash(cell), hash(cell + vec2(1.0, 0.0)), f.x), mix(hash(cell + vec2(0.0, 1.0)), hash(cell + vec2(1.0)), f.x), f.y);
}

void vertex() {
	v_local = VERTEX;
}

void fragment() {
	vec3 colour = texture(face, UV).rgb * ink.rgb;

	float grey = dot(colour, vec3(0.299, 0.587, 0.114));
	colour = mix(colour, mix(vec3(grey), colour, 0.3) * 0.42, exhausted);

	// Burns from the bottom corner up, along a ragged edge.
	float grain = noise(v_local.xy * 6.0) * 0.6 + noise(v_local.xy * 17.0) * 0.4;
	float along = clamp((v_local.x + v_local.y) * 0.4 + 0.5, 0.0, 1.0);
	float left = mix(along, grain, 0.55) - (dissolve * 1.3 - 0.15);
	if (dissolve > 0.0 && left < 0.0) {
		discard;
	}
	float ember = step(0.0001, dissolve) * (1.0 - smoothstep(0.0, 0.14, left));

	ALBEDO = mix(colour, vec3(0.0), ember) * (1.0 - own_light);
	EMISSION = colour * own_light * (1.0 - ember) + burn_colour.rgb * ember * ember * 4.0 + flash.rgb * flash.a;
	ROUGHNESS = 0.55;
	SPECULAR = 0.25;
}
