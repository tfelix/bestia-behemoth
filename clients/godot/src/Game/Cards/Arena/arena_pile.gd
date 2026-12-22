class_name ArenaPile
extends Node3D

## A pile of cards in its slot on the board: a master's deck, face down, or grave, face up. It is as high as it has cards.

enum Kind { DECK, GRAVE }

const _CARD_HEIGHT := 0.012
## A deck this low is counted without being asked.
const _LOW_DECK := 10
const _GRAVE_DIMMED := 0.45

@export var kind := Kind.DECK
@export var stack: MeshInstance3D
@export var top: MeshInstance3D
@export var count_label: Label3D

var count := 0
var is_hovered := false

var _printer: CardPrinter


func setup(printer: CardPrinter) -> void:
	_printer = printer
	stack.mesh = CardSlab.of(ArenaCard.SIZES[ArenaCard.Look.FULL])
	top.mesh = stack.mesh
	for side in [CardSlab.Side.FACE, CardSlab.Side.BACK]:
		top.set_surface_override_material(side, printer.back())
	top.set_surface_override_material(CardSlab.Side.RIM, printer.rim())
	top.set_instance_shader_parameter(&"exhausted", _GRAVE_DIMMED if kind == Kind.GRAVE else 0.0)
	count_label.modulate.a = 0.0


func _process(delta: float) -> void:
	var is_counted := is_hovered or (kind == Kind.DECK and count > 0 and count <= _LOW_DECK)
	count_label.modulate.a = move_toward(count_label.modulate.a, 1.0 if is_counted else 0.0, delta * 6.0)
	count_label.outline_modulate.a = count_label.modulate.a
	count_label.visible = count_label.modulate.a > 0.01


## [param top_rules_id] is the card on top of a grave.
func show_cards(new_count: int, top_rules_id: int = 0) -> void:
	count = new_count
	count_label.text = str(count)
	stack.visible = count > 1
	top.visible = count > 0
	var height := maxf(0.0, (count - 1) * _CARD_HEIGHT)
	stack.scale = Vector3(1, 1, maxf(height, 0.001) / CardSlab.THICKNESS)
	stack.position.y = height / 2.0
	top.position.y = height + CardSlab.THICKNESS / 2.0
	if kind == Kind.GRAVE:
		# Thrown onto the pile rather than put, but the same way each time.
		top.rotation.y = 0.12 * sin(count * 2.4)
		if top_rules_id != 0:
			top.set_surface_override_material(CardSlab.Side.FACE, _printer.full(top_rules_id))
	count_label.position.y = height + 0.35


func add_card(rules_id: int = 0) -> void:
	show_cards(count + 1, rules_id)


func remove_card() -> void:
	show_cards(maxi(count - 1, 0))


## Where the next card lands, and how it lies there.
func landing() -> Vector3:
	return global_position + Vector3.UP * (count * _CARD_HEIGHT + 0.03)


func facing() -> Quaternion:
	return ArenaCard.LYING * ArenaCard.FACE_DOWN if kind == Kind.DECK else ArenaCard.LYING


func hit_distance(from: Vector3, direction: Vector3) -> float:
	var height := maxf(count * _CARD_HEIGHT, 0.05)
	var hit = (global_transform * AABB(Vector3(-0.55, 0.0, -0.75), Vector3(1.1, height, 1.5))).intersects_ray(from, direction)
	return from.distance_to(hit) if hit != null else INF
