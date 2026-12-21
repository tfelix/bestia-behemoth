class_name Minimap
extends PanelContainer

## The map corner of the HUD, top right under the clock.
##
## Only there when the player is carrying a chart. That is not a flourish - charts are the only source of
## map knowledge in this game, so a player with none has a minimap that would be entirely fog, and an empty
## panel reads as a broken widget rather than as something to go and earn.
##
## Shows a kilometre or so of ground at four metres to the pixel, following the player. It does not pan or
## zoom: the overlay is for looking around, and this is for knowing where you are.

## The player clicked the minimap at [param at] world metres: the full map opens there.
signal pointed(at: Vector2)

## Level 2 is four metres to the pixel, so the panel below shows about a kilometre across. Close enough
## that the plan style is drawing streets and buildings rather than the atlas drawing terrain.
const _LEVEL := 2

## How often the services in view are re-asked after. A glance at a corner of the screen can wait a couple of
## minutes to learn a shop has gone; the overlay, which is read, asks more often.
const _SERVICES_REFRESH_SECONDS := 120.0

@onready var _view: MapView = $Margin/View
@onready var _hint: Label = $Margin/Hint
## Where the player stands, as a grid reference. Its tooltip has the voxel, in the order /carve takes it.
@onready var _reference: Label = $Margin/Reference

var _entities: EntityManager


func setup(source: MapSource, entities: Node) -> void:
	_entities = entities as EntityManager
	_view.follow_player = true
	_view.interactive = false
	_view.pointed.connect(func(at: Vector2) -> void: pointed.emit(at))
	_view.services_refresh_seconds = _SERVICES_REFRESH_SECONDS
	_view.setup(source, entities)
	_view.go_to_level(_LEVEL)


func set_gm_mana_layer(layer: GmManaLayerSMSG) -> void:
	_view.gm_mana_layer = layer


func set_has_chart(has_chart: bool) -> void:
	visible = has_chart


func _ready() -> void:
	add_to_group("world_blocking_ui")
	visible = false
	_hint.text = "M"


## Polled, since the server sends a position only every few tiles of a walk.
func _process(_delta: float) -> void:
	var player := _entities.get_controlled_entity() if visible and _entities != null else null
	if player == null:
		return
	_reference.text = _view.grid_ref_of(_view.player_metres())
	var voxel := Vector3i(TileSpace.to_server_axes(player.get_logical_position()))
	_reference.tooltip_text = "%d %d %d" % [voxel.x, voxel.y, voxel.z]


## The player's own marks, drawn here as well as on the overlay.
##
## Shown but not editable here: a click opens the full map, where they are.
func set_marks(marks: MapMarks) -> void:
	_view.marks = marks


## The service kinds switched off in the overlay's legend. The minimap has no legend of its own; it follows
## that one, because "my map" is one map however many windows show it.
func set_hidden_services(kinds: Array[String]) -> void:
	_view.hidden_services = kinds.duplicate()


## The player's position in world metres, or null. Forwarded so callers that need it - the compass, which
## reckons every bearing from where the player is - do not each redo the voxel-to-metre conversion.
func player_metres() -> Variant:
	return _view.player_metres()


func redraw() -> void:
	_view.queue_redraw()
