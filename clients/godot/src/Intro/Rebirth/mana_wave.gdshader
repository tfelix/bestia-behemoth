// The front of Mana Eruption: a shell of raw mana, bright along its rim and torn by streaks that race outwards.

shader_type spatial;
render_mode unshaded, blend_add, cull_disabled, depth_draw_never, fog_disabled, shadows_disabled;

uniform sampler2D noise_texture : repeat_enable;
uniform vec4 colour : source_color = vec4(0.45, 0.2, 1.0, 1.0);
uniform vec4 hot_colour : source_color = vec4(0.86, 0.78, 1.0, 1.0);
uniform float brightness = 2.2;

void fragment() {
	float rim = pow(1.0 - abs(dot(NORMAL, VIEW)), 2.6);
	float torn = texture(noise_texture, vec2(UV.x * 5.0, UV.y * 2.0 - TIME * 1.4)).r;
	float streaks = smoothstep(0.52, 0.8, torn);

	ALBEDO = mix(colour.rgb, hot_colour.rgb, rim) * brightness;
	ALPHA = clamp(rim * 1.1 + streaks * 0.45, 0.0, 1.0);
}
