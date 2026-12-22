// Turns a mesh to the camera and keeps its scale, so an effect can be drawn at any size.
mat4 facing_camera(mat4 model, mat4 camera) {
	return mat4(
			camera[0] * length(model[0].xyz),
			camera[1] * length(model[1].xyz),
			camera[2] * length(model[2].xyz),
			model[3]);
}
