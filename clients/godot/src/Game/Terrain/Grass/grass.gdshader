// The field and every herb, shrub and reed draw with this. See grass.gdshaderinc.
shader_type spatial;
render_mode cull_disabled;
// Marks where grass is what one sees, for GroundMark and AreaMarker to draw over.
stencil_mode write, compare_always, 1;

#include "res://Game/Terrain/Grass/grass.gdshaderinc"
