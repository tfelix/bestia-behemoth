class_name SkillFx extends Resource
## The shape a skill takes as it goes off, played by [SkillFxPlayer]. Its colours come with the skill, see
## [member AttackResource.fx_palette], so one shape serves every element.

## Shown as the skill goes off.
@export var cast: Array[SkillFxPart] = []
## None for a skill that lands at once.
@export var flight: SkillFxFlight
## Shown where the skill lands, once it is there, and again for every further missile.
@export var landing: Array[SkillFxPart] = []
## Shown on every body the skill damages or heals, once per hit.
@export var hit: Array[SkillFxPart] = []
## What each single strike of a storm looks like, a meteor for one. The server says where each lands.
@export var strike: SkillFx
@export var shake: CameraShake
