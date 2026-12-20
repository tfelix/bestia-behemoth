class_name MasterPanel
extends PanelContainer

## One master on the card board's side panel: name, health, clock, mana pool, and the deck, grave and banished
## counts.

const _MANA_ORDER := ["fire", "water", "earth", "wind", "holy", "shadow", "normal"]

var _name: Label
var _health: Label
var _clock: Label
var _mana: HBoxContainer
var _piles: Label


func _init() -> void:
	set_targeted(false)
	var rows := UiStyle.vbox(4)
	add_child(rows)

	var top := UiStyle.hbox(8)
	_name = UiStyle.label("", 15, UiStyle.TEXT)
	_name.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	_name.clip_text = true
	top.add_child(_name)
	_clock = UiStyle.label("", 15, UiStyle.MUTED)
	top.add_child(_clock)
	rows.add_child(top)

	var middle := UiStyle.hbox(8)
	_health = UiStyle.label("", 20, UiStyle.HP_FILL)
	_health.tooltip_text = tr("CARD_BOARD_HEALTH")
	_health.mouse_filter = Control.MOUSE_FILTER_PASS
	middle.add_child(_health)
	_mana = UiStyle.hbox(4)
	_mana.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	_mana.alignment = BoxContainer.ALIGNMENT_END
	middle.add_child(_mana)
	rows.add_child(middle)

	_piles = UiStyle.label("", 12, UiStyle.MUTED)
	rows.add_child(_piles)


func show_master(master: CardMatchMaster, clock_ms: int, clock_running: bool) -> void:
	_name.text = master.Name
	_health.text = "♥ %d" % master.Health
	_piles.text = tr("CARD_BOARD_PILES").format({"deck": master.DeckSize, "hand": master.HandSize, "grave": master.Grave.size(), "banished": master.Banished.size()})
	_clear_mana()
	for element in _MANA_ORDER:
		var amount: int = master.Mana.get(element, 0)
		if amount > 0:
			_mana.add_child(_pip(element, amount))
	set_clock(clock_ms, clock_running)


## Ringed while the master may be picked as a target.
func set_targeted(targeted: bool) -> void:
	var border: Color = BoardCard.RING_COLORS[BoardCard.Ring.TARGET] if targeted else Color.TRANSPARENT
	add_theme_stylebox_override("panel", UiStyle.flat(UiStyle.ROW_BG, 6, 8, border, 3 if targeted else 0))


func set_clock(left_ms: int, running: bool) -> void:
	var seconds := int(ceil(left_ms / 1000.0))
	@warning_ignore("integer_division")
	_clock.text = "%d:%02d" % [seconds / 60, seconds % 60]
	var low := seconds < 60
	_clock.add_theme_color_override("font_color", UiStyle.DANGER if low and running else (UiStyle.ACCENT if running else UiStyle.MUTED))


func _pip(element: String, amount: int) -> Control:
	var tint: Color = CardFace.ELEMENT_COLORS.get(element, CardFace.ELEMENT_COLORS["normal"])
	var pip := UiStyle.label(str(amount), 13, Color.WHITE)
	pip.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	pip.custom_minimum_size = Vector2(24, 24)
	pip.add_theme_stylebox_override("normal", UiStyle.flat(tint.darkened(0.25), 12, 2, tint.lightened(0.3), 1))
	pip.tooltip_text = tr("ELEMENT_" + element.to_upper())
	pip.mouse_filter = Control.MOUSE_FILTER_PASS
	return pip


func _clear_mana() -> void:
	for child in _mana.get_children():
		_mana.remove_child(child)
		child.queue_free()
