shader_type canvas_item;
render_mode unshaded;
// What a CanvasGroup shows drifts apart like smoke: wisps rise from it, soften and thin out.

// 0 is the plain picture, 1 is gone.
uniform float smoke : hint_range(0.0, 1.0) = 0.0;
uniform sampler2D screen_texture : hint_screen_texture, repeat_disable, filter_linear_mipmap;

const int TAPS = 12;

float hash(vec2 p) {
	return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

float noise(vec2 p) {
	vec2 i = floor(p);
	vec2 f = fract(p);
	f = f * f * (3.0 - 2.0 * f);
	return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x), mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0)), f.x), f.y);
}

float wisps(vec2 p) {
	return noise(p) * 0.55 + noise(p * 2.1 + 5.3) * 0.3 + noise(p * 4.3 + 1.7) * 0.15;
}

void fragment() {
	float aspect = SCREEN_PIXEL_SIZE.y / SCREEN_PIXEL_SIZE.x;
	vec2 at = SCREEN_UV * vec2(aspect, 1.0);

	// Every wisp comes loose at its own time.
	float loose = clamp(smoke * 1.6 - wisps(at * 5.0) * 0.6, 0.0, 1.0);
	vec2 curl = vec2(wisps(at * 7.0 + vec2(0.0, smoke * 2.5)), wisps(at * 7.0 + vec2(9.0, smoke * 2.5))) - 0.5;
	vec2 drift = (curl * 0.3 + vec2(0.0, 0.08)) * loose;

	float spread = loose * 0.022;
	vec4 sum = vec4(0.0);
	for (int tap = 0; tap < TAPS; tap++) {
		float turn = float(tap) * 2.399963;
		vec2 off = vec2(cos(turn), sin(turn)) * sqrt((float(tap) + 0.5) / float(TAPS)) * spread;
		sum += textureLod(screen_texture, SCREEN_UV + (drift + off) * vec2(1.0 / aspect, 1.0), loose * 2.0);
	}
	sum /= float(TAPS);

	if (sum.a > 0.0001) {
		sum.rgb /= sum.a;
	}
	sum.a *= 1.0 - smoothstep(0.4, 1.0, loose);
	COLOR *= sum;
}
