shader_type spatial;
// Two-sided: a gable end is a single sheet.
render_mode cull_disabled;

#define PROP_BUILDING
#include "res://Game/World/Shader/prop.gdshaderinc"
