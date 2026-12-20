extends ConfirmationDialog
class_name ChartMergeDialog
## Joins the chart that was used with a second one: drag a chart from the inventory into the slot, or pick it from
## the list. Merge casts Merge Charts, which makes one new chart of both. The server checks the same, see
## MergeCharts.kt.

signal merge_picked(first_unique_id: int, second_unique_id: int)

## `chart` in items.yml.
const CHART_ITEM_ID := 20

@onready var _used: Label = %Used
@onready var _slot: PanelContainer = %Slot
@onready var _slot_label: Label = %SlotLabel
@onready var _rows: VBoxContainer = %Rows

var _first_unique_id := 0
var _second_unique_id := 0
var _choices := ButtonGroup.new()
var _row_by_unique_id: Dictionary[int, Button] = {}


func _ready() -> void:
	title = tr("CHART_MERGE_TITLE")
	ok_button_text = tr("CHART_MERGE_CONFIRM")
	confirmed.connect(_on_confirmed)
	canceled.connect(queue_free)
	_slot.set_drag_forwarding(Callable(), _can_drop_chart, _drop_chart)


## [param used] is the chart that was used; [param others] are the other charts held, as [InventoryItemResource]s.
func open_for(used: InventoryItemResource, others: Array) -> void:
	_first_unique_id = used.unique_id
	_used.text = tr("CHART_MERGE_USED") % _describe(used)
	_slot_label.text = tr("CHART_MERGE_SLOT_EMPTY")

	for chart in others:
		var row := Button.new()
		row.toggle_mode = true
		row.button_group = _choices
		row.focus_mode = Control.FOCUS_NONE
		row.alignment = HORIZONTAL_ALIGNMENT_LEFT
		row.text = _describe(chart)
		row.pressed.connect(_pick.bind(chart.unique_id, row.text))
		_rows.add_child(row)
		_row_by_unique_id[chart.unique_id] = row
	if others.is_empty():
		_rows.add_child(UiStyle.label(tr("CHART_MERGE_NONE"), 12, UiStyle.MUTED))

	get_ok_button().disabled = true
	popup_centered()


func _describe(chart: InventoryItemResource) -> String:
	var chart_name := chart.title if not chart.title.is_empty() else tr(chart.item.name_key)
	return "%s  #%d" % [chart_name, chart.unique_id]


func _pick(unique_id: int, text: String) -> void:
	_second_unique_id = unique_id
	_slot_label.text = text
	get_ok_button().disabled = false


func _can_drop_chart(_at_position: Vector2, data: Variant) -> bool:
	if typeof(data) != TYPE_DICTIONARY or data.get("source") != "inventory_item":
		return false
	var unique_id: int = data.get("unique_id", 0)
	return data.get("id") == CHART_ITEM_ID and unique_id != _first_unique_id and _row_by_unique_id.has(unique_id)


func _drop_chart(_at_position: Vector2, data: Variant) -> void:
	var row := _row_by_unique_id[data.get("unique_id")]
	row.button_pressed = true
	_pick(data.get("unique_id"), row.text)


func _on_confirmed() -> void:
	merge_picked.emit(_first_unique_id, _second_unique_id)
	queue_free()
