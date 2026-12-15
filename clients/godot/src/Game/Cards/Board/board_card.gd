class_name BoardCard
extends Control

## One card on the card board: a small [CardFace] with what the match changed on it. A Bestia shows its attack and
## health left, and a card shows whether it is exhausted, drowsy or venomed. A ring tells the player what a click
## would do.

## On the press, not the release: the board starts aiming from a held card.
signal pressed(card: BoardCard, button: MouseButton)

enum Ring { NONE, PLAYABLE, SELECTED, TARGET, ATTACKING }

const RING_COLORS := {
	Ring.PLAYABLE: Color(1.0, 0.82, 0.35),
	Ring.SELECTED: Color(0.36, 0.72, 0.68),
	Ring.TARGET: Color(0.95, 0.40, 0.35),
	Ring.ATTACKING: Color(0.95, 0.55, 0.25),
}

## The field id for a card on the field, the hand position for a card in the hand, the spell id on the chain.
var id := 0
var rules_id := 0

var _face: CardFace
var _ring: Panel
var _badges: HBoxContainer
var _numbers: Label


func _init(card_rules_id: int, card_width: int) -> void:
	rules_id = card_rules_id
	custom_minimum_size = Vector2(card_width, round(card_width * CardFace.ASPECT))
	mouse_filter = Control.MOUSE_FILTER_STOP

	_face = CardFace.new()
	_face.rules_id = card_rules_id
	_face.width = card_width
	_face.preview_on_hover = true
	_face.gui_input.connect(_on_face_input)
	add_child(_face)

	_ring = Panel.new()
	_ring.set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
	_ring.mouse_filter = Control.MOUSE_FILTER_IGNORE
	_ring.visible = false
	add_child(_ring)

	_badges = UiStyle.hbox(2)
	_badges.position = Vector2(6, round(card_width * 0.22))
	_badges.mouse_filter = Control.MOUSE_FILTER_IGNORE
	add_child(_badges)


## Attack and health left, drawn over the printed ones. Only for a Bestia on the field.
func show_numbers(attack: int, health: int, printed_health: int) -> void:
	if _numbers == null:
		_numbers = UiStyle.label("", 15, UiStyle.TEXT)
		_numbers.add_theme_stylebox_override("normal", UiStyle.flat(Color(0, 0, 0, 0.8), 4, 3))
		_numbers.add_theme_constant_override("outline_size", 3)
		_numbers.mouse_filter = Control.MOUSE_FILTER_IGNORE
		add_child(_numbers)
	_numbers.text = "%d / %d" % [attack, health]
	_numbers.add_theme_color_override("font_color", UiStyle.DANGER if health < printed_health else UiStyle.TEXT)
	_numbers.reset_size()
	_numbers.position = Vector2(custom_minimum_size.x - _numbers.size.x - 4, custom_minimum_size.y - _numbers.size.y - 4)


## Exhausted cards are dimmed: they cannot attack, guard or give mana until their master's next Dawn.
func show_state(exhausted: bool, drowsy: bool, venomed: bool) -> void:
	_face.modulate = Color(0.55, 0.55, 0.6) if exhausted else Color.WHITE
	for child in _badges.get_children():
		child.queue_free()
	if exhausted:
		_badge("⟲", tr("CARD_BOARD_EXHAUSTED"))
	if drowsy:
		_badge("z", tr("CARD_BOARD_DROWSY"))
	if venomed:
		_badge("☠", tr("CARD_BOARD_VENOMED"))


## A card the master sends to the bottom of the deck while arranging.
func show_sent_down(down: bool) -> void:
	_face.modulate = Color(0.5, 0.5, 0.55) if down else Color.WHITE
	for child in _badges.get_children():
		child.queue_free()
	if down:
		_badge("↓", tr("CARD_BOARD_TO_BOTTOM"))


func set_ring(ring: Ring) -> void:
	_ring.visible = ring != Ring.NONE
	if ring != Ring.NONE:
		var width := 4 if ring == Ring.SELECTED or ring == Ring.ATTACKING else 3
		_ring.add_theme_stylebox_override("panel", UiStyle.flat(Color.TRANSPARENT, 8, 0, RING_COLORS[ring], width))


func _badge(glyph: String, tooltip: String) -> void:
	var badge := UiStyle.label(glyph, 13, UiStyle.TEXT)
	badge.add_theme_stylebox_override("normal", UiStyle.flat(Color(0, 0, 0, 0.75), 8, 3))
	badge.tooltip_text = tooltip
	badge.mouse_filter = Control.MOUSE_FILTER_PASS
	_badges.add_child(badge)


func _on_face_input(event: InputEvent) -> void:
	var click := event as InputEventMouseButton
	if click != null and click.pressed and (click.button_index == MOUSE_BUTTON_LEFT or click.button_index == MOUSE_BUTTON_RIGHT):
		pressed.emit(self, click.button_index)
