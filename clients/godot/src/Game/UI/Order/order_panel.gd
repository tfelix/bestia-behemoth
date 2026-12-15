class_name OrderPanel
extends PanelContainer

## The Order window: the played master's Order and rank, and how all three Orders do in this Covenant week. Asks
## the server whenever it is shown. Built in code, like [LetterPanel].

## The wire values of CovenantResultId, as the keys of their texts.
const _LAST_WEEK_KEYS := {
	1: "COVENANT_LAST_FOOTHOLD", 2: "COVENANT_LAST_MISSED", 3: "COVENANT_LAST_MET", 4: "COVENANT_LAST_EXCEEDED",
}

var _title: Label
var _rank_bar: ProgressBar
var _rank_points: Label
var _week: Label
var _bars: VBoxContainer
var _reading: Label
var _gauge: Label


func _ready() -> void:
	add_theme_stylebox_override("panel", UiStyle.flat(UiStyle.PANEL_BG, 0, 10))
	custom_minimum_size = Vector2(380, 0)
	_build()

	ConnectionManager.faction_standing_received.connect(_show)
	visibility_changed.connect(_on_visibility_changed)


func _build() -> void:
	var layout := VBoxContainer.new()
	layout.add_theme_constant_override("separation", 8)
	add_child(layout)

	_title = UiStyle.label("", 16, UiStyle.ACCENT)
	layout.add_child(_title)
	_rank_bar = UiStyle.bar(UiStyle.EXP_FILL, 8)
	layout.add_child(_rank_bar)
	_rank_points = UiStyle.label("", 12, UiStyle.MUTED)
	layout.add_child(_rank_points)

	layout.add_child(HSeparator.new())
	_week = UiStyle.label("", 14)
	layout.add_child(_week)
	_bars = VBoxContainer.new()
	_bars.add_theme_constant_override("separation", 6)
	layout.add_child(_bars)
	_reading = UiStyle.label("", 12, UiStyle.MUTED)
	_reading.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	layout.add_child(_reading)
	_gauge = UiStyle.label("", 13, UiStyle.ACCENT)
	_gauge.visible = false
	layout.add_child(_gauge)


func _on_visibility_changed() -> void:
	if is_visible_in_tree() and ConnectionManager.is_ready_to_send():
		ConnectionManager.request_faction_standing()


func _show(message: FactionStandingSMSG) -> void:
	_show_rank(message)
	_week.text = tr("COVENANT_WEEK") % message.Week + ("  " + tr("COVENANT_FOOTHOLD") if message.Foothold else "")
	for child in _bars.get_children():
		child.queue_free()
	for bar in message.Bars:
		_bars.add_child(_bar_row(bar, message.Ascendant.has(bar.Faction)))
	_reading.text = _reading_of(message)
	# Only the World Gauge and True Hour read T; a plain look at the window keeps the last reading.
	if message.TPercent > 0:
		_gauge.text = tr("WORLD_GAUGE_T") % message.TPercent
		_gauge.visible = true


func _show_rank(message: FactionStandingSMSG) -> void:
	var sworn := message.Faction != OrderBadgeLine.NONE
	_title.text = tr("ORDER_RANK") % [OrderBadgeLine.name_of(message.Faction), message.Rank] if sworn else tr("ORDER_UNSWORN")
	_title.add_theme_color_override("font_color", OrderBadgeLine.colour_of(message.Faction) if sworn else UiStyle.MUTED)
	_rank_bar.visible = sworn
	_rank_points.visible = sworn
	if not sworn:
		return
	if message.NextRankPoints > 0:
		UiStyle.set_bar(_rank_bar, message.RankPoints, message.NextRankPoints)
		_rank_points.text = tr("ORDER_RANK_POINTS") % [message.RankPoints, message.NextRankPoints]
	else:
		UiStyle.set_bar(_rank_bar, 1, 1)
		_rank_points.text = tr("ORDER_RANK_HIGHEST") % message.RankPoints


## The Order's name, its bar toward the quota, last week's result and the points it banked in this world.
func _bar_row(bar: CovenantBarInfo, ascendant: bool) -> Control:
	var row := VBoxContainer.new()
	var head := UiStyle.hbox()
	var order_name := UiStyle.label(OrderBadgeLine.name_of(bar.Faction), 13, OrderBadgeLine.colour_of(bar.Faction))
	order_name.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	head.add_child(order_name)
	var score := tr("COVENANT_SCORE") % [bar.Score, bar.Quota] if bar.Quota > 0 else str(bar.Score)
	head.add_child(UiStyle.label(score, 12))
	row.add_child(head)

	var progress := UiStyle.bar(OrderBadgeLine.colour_of(bar.Faction), 10)
	UiStyle.set_bar(progress, bar.Score, max(bar.Quota, 1) if bar.Quota > 0 else max(bar.Score, 1))
	row.add_child(progress)

	var details: Array[String] = []
	if _LAST_WEEK_KEYS.has(bar.LastWeek):
		details.append(tr(_LAST_WEEK_KEYS[bar.LastWeek]))
	details.append(tr("COVENANT_ADVANTAGE_POINTS") % bar.AdvantagePoints)
	if ascendant:
		details.append(tr("COVENANT_ASCENDANT"))
	row.add_child(UiStyle.label(" · ".join(details), 11, UiStyle.MUTED))
	return row


func _reading_of(message: FactionStandingSMSG) -> String:
	if message.CircleOpposes == OrderBadgeLine.NONE:
		return tr("COVENANT_READING_NONE")
	return tr("COVENANT_READING") % OrderBadgeLine.name_of(message.CircleOpposes)
