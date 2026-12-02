extends OmniLight3D
class_name LuminanceGlow

## The steady light of a Luminance enchantment: night and day, with no flame and no flicker. Its range is what the
## server sends in [member WornGearComponentSMSG.GlowMetres], so everyone nearby sees the same glow.

const _COLOUR := Color(0.72, 0.86, 1.0)
const _ENERGY := 0.6
## A metre's glow already reads at chest height; the light hangs a little above the wearer.
const _HEIGHT := 1.6


## The glow of [param host] for [param metres], made on the first glowing item and kept. Null while none glows.
static func shown_on(host: Node3D, glow: LuminanceGlow, metres: int) -> LuminanceGlow:
	if glow == null:
		if metres <= 0:
			return null
		glow = LuminanceGlow.new()
		glow.light_color = _COLOUR
		glow.light_energy = _ENERGY
		glow.shadow_enabled = false
		glow.position = Vector3(0.0, _HEIGHT, 0.0)
		host.add_child(glow)
	glow.visible = metres > 0
	glow.omni_range = maxf(1.0, float(metres))
	return glow
