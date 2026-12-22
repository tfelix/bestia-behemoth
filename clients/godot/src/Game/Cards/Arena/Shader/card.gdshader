shader_type spatial;
render_mode cull_back, diffuse_burley, specular_schlick_ggx;
// One side of a card in the arena. The face, the back and the rim are three materials of this shader, so that all of
// a card fades and burns away together.

#include "res://Game/Cards/Foil/foil_light.gdshaderinc"

uniform sampler2D face : source_color, filter_linear_mipmap_anisotropic, repeat_disable, hint_default_white;
uniform vec4 paper_tint : source_color = vec4(1.0);
// The share of the picture that glows by itself: enough to read a card that lies in a shadow.
uniform float own_light : hint_range(0.0, 1.0) = 0.62;

uniform bool is_foil = false;
uniform float cut = 0.0;
// The picture's corners on the card. Only the picture is foil here, so the text stays easy to read.
uniform vec2 foil_from = vec2(0.0);
uniform vec2 foil_to = vec2(1.0);
uniform float aspect = 1.4;
// Weaker than on a card held up close: the element has to stay readable from afar.
const float FOIL_SHARE = 0.6;

instance uniform float exhausted = 0.0;
instance uniform vec4 flash_colour : source_color = vec4(1.0, 1.0, 1.0, 0.0);
// 0 is whole, 1 is gone.
instance uniform float dissolve = 0.0;
instance uniform vec4 burn_colour : source_color = vec4(1.0, 0.45, 0.12, 1.0);

varying vec3 v_local;
varying flat vec2 v_lean;

void vertex() {
	v_local = VERTEX;
	vec3 to_camera = normalize((inverse(MODEL_MATRIX) * vec4(CAMERA_POSITION_WORLD, 1.0)).xyz);
	v_lean = to_camera.xy * vec2(1.0, -1.0);
}

void fragment() {
	vec3 colour = texture(face, UV).rgb * paper_tint.rgb;
	if (is_foil && all(greaterThan(UV, foil_from)) && all(lessThan(UV, foil_to))) {
		colour = ink_on_foil(colour, foil_light((UV - 0.5) * vec2(1.0, aspect), v_lean, cut, TIME) * FOIL_SHARE);
	}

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
	EMISSION = colour * own_light * (1.0 - ember) + burn_colour.rgb * ember * ember * 4.0 + flash_colour.rgb * flash_colour.a;
	ROUGHNESS = 0.55;
	SPECULAR = 0.25;
}
