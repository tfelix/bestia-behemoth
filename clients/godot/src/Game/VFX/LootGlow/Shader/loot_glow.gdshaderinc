// What every part of a loot glow shares, from Binbun's Loot VFX (CC0). The look of a tier is per instance, so all
// drops share the same few materials.

instance uniform vec4 primary_color : source_color = vec4(1.0);
instance uniform vec4 secondary_color : source_color = vec4(0.5, 0.5, 0.5, 1.0);
instance uniform float emission = 2.0;
instance uniform float hue_variation : hint_range(0.0, 1.0) = 0.01;

uniform sampler2D noise_texture : repeat_enable;

vec3 shift_hue(vec3 color, float turns) {
	vec3 grey_axis = vec3(0.57735);
	vec3 grey = grey_axis * dot(grey_axis, color);
	vec3 chroma = color - grey;
	return grey + chroma * cos(turns * TAU) + cross(grey_axis, chroma) * sin(turns * TAU);
}

// The shift can push a channel below zero, which the scene's bloom turns into flashing blobs.
vec3 glow_color(float heat, float hue_turns) {
	return max(shift_hue(mix(secondary_color.rgb, primary_color.rgb, heat), hue_turns * hue_variation), 0.0) * emission;
}

// Metres. Lifts the glow over the grass around the drop, as item_billboard.gdshader does for the icon, but by less, so
// the glow stays behind the icon.
const float DEPTH_PULL = 0.9;

// A part has one depth all over, its middle's, so no side of it reaches in front of the icon or into a slope.
vec4 over_the_grass(vec3 vertex, mat4 modelview, mat4 projection) {
	vec4 clip = projection * modelview * vec4(vertex, 1.0);
	// Never past the camera, where the projection would flip it.
	vec4 pulled = projection * vec4(0.0, 0.0, min(modelview[3].z + DEPTH_PULL, -0.05), 1.0);
	return vec4(clip.xy, pulled.z / pulled.w * clip.w, clip.w);
}
