class_name DeckStick

## Below this a stick is at rest. Worn sticks do not come back to zero.
const _DEAD_ZONE := 0.22


## [param raw] without the dead zone: zero at rest, and from there evenly up to a length of 1.
static func shaped(raw: Vector2) -> Vector2:
	var strength := raw.length()
	if strength <= _DEAD_ZONE:
		return Vector2.ZERO
	return raw / strength * minf((strength - _DEAD_ZONE) / (1.0 - _DEAD_ZONE), 1.0)
