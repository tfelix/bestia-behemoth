class_name SkillFxPart extends Resource
## One piece of a [SkillFx]: an effect scene, a look on the body itself, or both. Says on whom and how large.

enum At { CASTER, TARGET, SPOT }
enum Height { GROUND, BODY, HEAD }
enum Sized {
	## As large on everybody, for what covers an area the server fixed.
	AS_BUILT,
	## Grows with the body it is drawn on, for a shield around it.
	BY_BODY,
	## Grows with the caster, for a blow: a giant strikes a larger one.
	BY_CASTER,
}

## Its root is a [VfxScene].
@export var scene: PackedScene
## Played on the body: it glows, or turns white. Needs [member at] to name one.
@export var look: EntityFxDef
@export var at := At.TARGET
## Where on the body. A [constant SPOT] has only its ground.
@export var height := Height.BODY
## None takes the colours of the skill.
@export var palette: VfxPalette
@export_range(0.1, 10.0, 0.05) var size := 1.0
@export var sized := Sized.AS_BUILT
## On the side of the body the camera sees. A small effect in the middle of a body is hidden by it.
@export var in_front := false
@export_range(0.1, 5.0, 0.05) var speed := 1.0
## Metres towards the target, so a swing starts in front of the caster rather than inside it.
@export_range(-3.0, 3.0, 0.05, "suffix:m") var ahead := 0.0
@export_range(0.0, 5.0, 0.05, "suffix:s") var delay := 0.0
## Turned from the caster towards the target. Off for what looks the same from every side.
@export var faces_target := false
## Carried along by the body it is drawn on.
@export var follows := false
## Ends an effect that would last until stopped. 0 for one that ends by itself.
@export_range(0.0, 20.0, 0.1, "suffix:s") var seconds := 0.0
## Shown again by the same skill while it still stands, it lasts another [member seconds] instead of starting anew. For a
## whirl that stands as long as a storm keeps striking.
@export var renews := false
