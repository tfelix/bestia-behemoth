class_name SkillFxFlight extends Resource
## How a [SkillFx] gets from its caster to what it strikes. The damage shows once it is there.

enum Path {
	## Flies from the caster.
	THROWN,
	## Falls out of the sky.
	FALLING,
	## Stands between caster and target at once, for [member seconds].
	BEAM,
	## Runs along the ground from the caster and arrives after [member seconds]. Its scene is a [VfxEruption].
	RUNNING,
}

@export var scene: PackedScene
@export var path := Path.THROWN
## None takes the colours of the skill.
@export var palette: VfxPalette
## On a caster as large as a master. A larger one throws larger things.
@export_range(0.1, 10.0, 0.05) var size := 1.0
## For [constant THROWN] and [constant FALLING].
@export_range(1.0, 60.0, 0.5, "suffix:m/s") var speed := 18.0
## How high a thrown one rises per metre flown.
@export_range(0.0, 0.5, 0.01) var arc := 0.0
## Where a falling one starts, seen from where it lands.
@export var falls_from := Vector3(0.0, 12.0, 0.0)
## Starts slowly and speeds up, as something heavy that falls.
@export var eases_in := false
## For [constant BEAM] and [constant RUNNING].
@export_range(0.05, 3.0, 0.05, "suffix:s") var seconds := 0.4

@export_group("Several")
@export_range(1, 8) var count := 1
## [member count] for every level of the skill, so it matches a skill that hits once per level.
@export var per_level := false
## The numbers of a skill with several hits appear this far apart as well.
@export_range(0.0, 1.0, 0.01, "suffix:s") var seconds_apart := DamageTagLayer.BLOW_INTERVAL_SECONDS
## How far around the spot they land. The first one always hits it.
@export_range(0.0, 5.0, 0.1, "suffix:m") var scatter := 0.0


func missiles_at(level: int) -> int:
	return count * maxi(level, 1) if per_level else count
