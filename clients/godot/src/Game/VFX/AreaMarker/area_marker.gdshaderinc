// One mesh lying on the ground, see area_marker.gd. Everything on it is drawn from how far a point is from the middle,
// so an area of any size keeps the same line width.

render_mode unshaded, cull_disabled, depth_draw_never;

uniform sampler2D circle_texture : source_color, filter_linear_mipmap_anisotropic, repeat_disable;

instance uniform vec4 tint : source_color = vec4(1.0);
instance uniform float opacity : hint_range(0.0, 1.0) = 1.0;
// Metres from the middle to the edge of the area, and to the edge of what a stray strike may reach.
instance uniform float reach = 0.5;
instance uniform float stray_reach = 0.5;
instance uniform bool has_circle = true;

varying vec2 from_middle;

// Drawn this much nearer than it lies, in metres, so the ground's own bumps do not cut into it.
const float NEARER = 0.15;

const vec3 DARK_RIM = vec3(0.006, 0.008, 0.02);
const float LINE = 0.05;
const float DASHES_PER_METRE = 1.0;

// The ring in magic_circle.svg between the runes and the star, as a share of the radius: the two turn against each other.
const float RUNES_FROM = 388.0 / 512.0;
const float RUNES_SPEED = 0.12;
const float STAR_SPEED = -0.2;

void vertex() {
	from_middle = VERTEX.xz;
	vec3 seen = (MODELVIEW_MATRIX * vec4(VERTEX, 1.0)).xyz;
	POSITION = PROJECTION_MATRIX * vec4(seen * (1.0 - NEARER / length(seen)), 1.0);
}

vec4 over(vec4 below, vec3 color, float alpha) {
	float sum = alpha + below.a * (1.0 - alpha);
	return vec4(mix(below.rgb * below.a, color, alpha) / max(sum, 0.0001), sum);
}

// A square line just inside `edge` metres from the middle, on a dark rim that shows on pale ground.
vec4 square(vec4 below, float edge, float strength) {
	float off = max(abs(from_middle.x), abs(from_middle.y)) - (edge - LINE * 0.5);
	float soft = fwidth(off);
	float wide = max(LINE * 0.5, soft * 0.6);
	below = over(below, DARK_RIM, (1.0 - smoothstep(wide, wide + LINE + soft, abs(off))) * 0.7 * strength);
	return over(below, tint.rgb, (1.0 - smoothstep(wide - soft * 0.5, wide + soft * 0.5, abs(off))) * strength);
}

vec4 circle(vec4 below) {
	vec2 at = from_middle / reach;
	float far = length(at);
	float turn = TIME * (far > RUNES_FROM ? RUNES_SPEED : STAR_SPEED);
	mat2 turned = mat2(vec2(cos(turn), sin(turn)), vec2(-sin(turn), cos(turn)));
	vec4 lines = textureGrad(circle_texture, turned * at * 0.5 + 0.5, turned * dFdx(at) * 0.5, turned * dFdy(at) * 0.5);
	below = over(below, tint.rgb, 0.1 * (1.0 - smoothstep(0.94, 0.96, far)));
	return over(below, mix(DARK_RIM, tint.rgb, smoothstep(0.0, 0.6, lines.r)), lines.a * (1.0 - step(1.0, far)));
}

vec4 marker() {
	vec2 away = abs(from_middle);
	float corner = smoothstep(reach * 0.72, reach * 0.74, min(away.x, away.y));
	vec4 color = vec4(tint.rgb, has_circle ? 0.0 : 0.08 * (1.0 - step(reach, max(away.x, away.y))));

	if (has_circle) {
		color = circle(color);
	}
	color = square(color, reach, mix(0.35, 0.9, corner));

	if (stray_reach > reach) {
		float along = (away.x > away.y ? from_middle.y : from_middle.x) * DASHES_PER_METRE;
		float dash = abs(fract(along) - 0.5) * 2.0;
		float soft = fwidth(along) * 2.0;
		color = square(color, stray_reach, 0.6 * smoothstep(0.45 - soft, 0.45 + soft, dash));
	}
	return vec4(color.rgb, color.a * opacity);
}
