class_name MapView
extends Control

## Draws a window onto the world map, out of what a [MapSource] fetches.
##
## Used twice: as the minimap, following the player at a fixed close zoom, and as the full overlay, panned
## and zoomed by hand. The difference is entirely in [member interactive] and [member follow_player] - the
## drawing is one thing, because a minimap is a map view that happens to be small.
##
## The view rests on one zoom level at a time, where a tile is drawn pixel for pixel. Only on the way from one to
## the next are tiles scaled, see [method _zoom]. Which symbols and names a level shows is [MapLayout]'s to say.
##
## [b]Uncharted ground is this view's own background.[/b] The server answers 404 for a tile the player has
## charted none of, and leaves the rest transparent where their charts stop - so the fog is simply whatever is
## painted underneath, and painting it is this control's job. There is no separate fog layer beyond that,
## because a mask composited on the client would mean the client had been sent the picture underneath it.

## Ground the player holds no chart of.
##
## Opaque, and that is the whole point rather than a styling choice: behind this control is the 3D world, so a
## translucent one shows the player the very ground their charts are meant to be withholding. Drawn here and
## not left to the hosting panel so that both views get it, and so the fog cannot be lost by restyling a
## window.
const _FOG := Color(0.11, 0.095, 0.08)

## The map's paper, as the server paints it (`AtlasPalette.paper`), and the ink of the rules round its margin.
const _PAPER := Color(0.9412, 0.9098, 0.8314)
const _BORDER_INK := Color(0.15, 0.11, 0.08, 0.85)

## Width of the margin round the world, in pixels: the overlay's, and the minimap's, which is too small for more.
const _BORDER_PIXELS := 24.0
const _BORDER_PIXELS_SMALL := 8.0

## The dark edge under every line and outline this view draws, so it reads over any tile.
const _MARKER_OUTLINE := Color(0.15, 0.11, 0.08)
## A treasure map's circle, in the gold the shimmer of Treasure Sense uses.
const _TREASURE_INK := Color(0.9, 0.68, 0.2)

## How each marker style the server sends is drawn, in drawing order: broad shapes first, so a war zone is never
## hidden under a province border. A war zone is blood red, so it is never read as a treasure map.
const _MARKER_STYLES := {
	"PROVINCE": {"ink": Color(0.35, 0.28, 0.22, 0.7), "fill": 0.0, "width": 2.0},
	"SETTLEMENT": {"ink": Color(0.45, 0.32, 0.20), "fill": 0.0, "width": 1.5},
	"STRONGHOLD_GROUNDS": {"ink": Color(0.85, 0.65, 0.20), "fill": 0.08, "width": 2.0},
	"PROTECTED_ZONE": {"ink": Color(0.30, 0.58, 0.88), "fill": 0.08, "width": 2.0},
	"WAR_ZONE": {"ink": Color(0.82, 0.16, 0.12), "fill": 0.15, "width": 2.0},
	"TREASURE": {"ink": _TREASURE_INK, "fill": 0.0, "width": 2.0},
}
const _MARKER_STYLE_DEFAULT := {"ink": Color(0.15, 0.11, 0.08), "fill": 0.0, "width": 1.5}

## The entities on the map, told apart by colour: red is the one being played, white the player's others, blue
## their party's, orange their guild.
const _PLAYER_ICON := preload("res://Game/UI/Map/Icons/marker_player.png")
const _OWNED_ICON := preload("res://Game/UI/Map/Icons/marker_owned.png")
const _GUILD_ICON := preload("res://Game/UI/Map/Icons/marker_guild.png")
const _PARTY_ICON := preload("res://Game/UI/Map/Icons/marker_party.png")
const _DETECTED_CREATURE_ICON := preload("res://Game/UI/Map/Icons/marker_detected_creature.png")
const _DETECTED_MASTER_ICON := preload("res://Game/UI/Map/Icons/marker_detected_master.png")
const _PREY_ICON := preload("res://Game/UI/Map/Icons/marker_prey.png")
const _MARK_ICON := preload("res://Game/UI/Map/Icons/marker_mark.png")
const _STOP_ICON := preload("res://Game/UI/Map/Icons/marker_stop.png")
const _DESTINATION_ICON := preload("res://Game/UI/Map/Icons/marker_destination.png")
const _FAILURE_ICON := preload("res://Game/UI/Map/Icons/marker_failure.png")
const _SEARCH_ICON := preload("res://Game/UI/Map/Icons/marker_search.png")
const _NORTH_ICON := preload("res://Game/UI/Map/Icons/marker_north.png")

## Edge of a marker icon at [member marker_scale] 1. Both views draw at 2, the 16 pixels the icons are made for.
const _MARKER_ICON_PIXELS := 8.0

## Where the marker icons that are not centred on their spot - see [constant _ICON_CENTRE] - touch it, in
## fractions of their size: a pin with its point, a flag with the foot of its pole, the magnifier with its lens.
const _MARK_ANCHOR := Vector2(0.19, 0.9)
const _STOP_ANCHOR := Vector2(0.48, 0.875)
const _DESTINATION_ANCHOR := Vector2(0.16, 1.0)
const _SEARCH_ANCHOR := Vector2(0.4, 0.39)

## The heading: an arrow head under the player's ball, pushed forward so only its point shows past the rim. In
## pixels from its own origin at [member marker_scale] 1. The notch is what stops it reading as a plain triangle.
const _ARROW_TIP := 6.0
const _ARROW_TAIL := 3.5
const _ARROW_HALF := 4.0
const _ARROW_NOTCH := 1.0
const _ARROW_OFFSET := 0.45

## How much of the dark hull the lighter one inside it covers. A ratio rather than a second set of lengths, so
## that resizing the marker keeps the outline an outline instead of swallowing it.
const _ARROW_FILL_RATIO := 0.62

## The red of the player's ball, so the arrow and the ball read as one marker.
const _PLAYER_INK := Color(0.87, 0.08, 0.08)

## The north mark: the arrow at the top edge and the letter under it. Fixed in size, as the view's frame is.
const _NORTH_COLOUR := Color(1.0, 0.94, 0.78)
const _NORTH_FONT_SIZE := 11
const _NORTH_ICON_PIXELS := 16.0
const _NORTH_INSET := 2.0

## Label ink, and the halo behind it. The halo is the fog colour so a name reads over any tile.
const _LABEL_COLOUR := Color(0.97, 0.93, 0.85)
const _LABEL_SELECTED := Color(1.0, 0.86, 0.35)
const _LABEL_HALO := Color(0.11, 0.095, 0.08, 0.8)

## A place name is printed the way the atlas would letter it: dark ink in a paper halo, which reads over the
## parchment and the woods where light text in a dark halo turned into a smudge.
const _PLACE_INK := Color(0.16, 0.11, 0.06)
const _PLACE_SELECTED := Color(0.62, 0.14, 0.10)
const _PLACE_HALO := Color(0.96, 0.91, 0.80, 0.92)

## Halo width in pixels, drawn as a font outline.
const _HALO_PIXELS := 4

## The hover card: how far from the pointer it sits, its padding, and its text sizes.
const _HOVER_OFFSET := Vector2(18.0, 18.0)
const _HOVER_PADDING := 6.0
const _HOVER_TITLE_SIZE := 14
const _HOVER_LINE_SIZE := 12
const _HOVER_FILL := Color(0.11, 0.095, 0.08, 0.94)
const _HOVER_BORDER := Color(0.62, 0.50, 0.32)

## The player's own marks. A cool ink against the warm one the world's places use, because the difference
## that matters at a glance is 'mine' against 'the world's' rather than which kind of place it is.
const _MARK_COLOUR := Color(0.62, 0.85, 1.0)
## Routes are drawn in the entity's slot colour from [OwnedSlots], over a dark edge like the marker's.
const _ROUTE_WIDTH := 2.0
const _DRAFT_DASH := 6.0
const _STOP_FONT_SIZE := 10

## The entity's colour as a spot on the ground under each stop, as a fraction of the icon. The pins and the flag
## are the same for everyone, so the spot is what says whose route it is.
const _STOP_SPOT_RATIO := 0.22

## Point size per settlement tier, and for everything that is not a settlement. A city's name carries further
## than a hamlet's for the same reason its symbol does.
const _LABEL_SIZES := {
	"CITY": 18,
	"TOWN": 16,
	"VILLAGE": 13,
	"HAMLET": 12,
}
const _LABEL_SIZE_DEFAULT := 12

## The settlement tiers, the first to get its name on the map first.
const TIERS: Array[String] = ["CITY", "TOWN", "VILLAGE", "HAMLET"]

## Radius in pixels of the symbol each tier has in the tiles of the atlas levels, as the server's `PlaceInk` draws it.
const _SYMBOL_RADII := {
	"CITY": 15.0,
	"TOWN": 11.0,
	"VILLAGE": 8.5,
	"HAMLET": 5.0,
}

## The names of the country and the seas: spaced capitals in soft ink, sized by how wide the region is on screen. The
## web client keeps to the same limits, so that both show the same names.
const _REGION_INK := Color(0.25, 0.17, 0.10, 0.72)
const _REGION_WATER_INK := Color(0.16, 0.29, 0.43, 0.8)
const _REGION_HALO := Color(0.96, 0.91, 0.80, 0.45)
const _REGION_MIN_PIXELS := 130.0
const _REGION_OVERRUN := 1.1
const _REGION_POINTS_PER_PIXEL := 0.07
const _REGION_POINTS_MIN := 12
const _REGION_POINTS_MAX := 22
const _LETTER_SPACING := 0.28
const _AREA_NAME_POINTS := 12

## The number on an icon that stands for several services.
const _COUNT_POINTS := 10

## How near a click has to land to count as hitting a symbol. Generous next to the symbols themselves.
const _PLACE_HIT_RADIUS := 14.0

## How near the pointer has to be to a border to be told whose it is.
const _BORDER_HIT_PIXELS := 6.0

## The service kinds there is a glyph for, in the order the legend lists them. The server's
## [code]MapService[/code] enum names; one it adds later still draws, as a plain dot, until it is given a
## glyph here.
const SERVICE_KINDS: Array[String] = [
	"MERCHANT", "MARKET", "INN", "TEMPLE", "GUARD", "WARD_STONE", "TOWN", "POST_OFFICE", "BESTIA_CENTER", "EMPYRITE_SEED",
	"STRONGHOLD", "WORLD_EVENT", "ATONEMENT_SHRINE",
]

## The service kinds drawn at every zoom, as the server lists them: places players travel to from afar.
const LANDMARK_KINDS: Array[String] = ["EMPYRITE_SEED", "STRONGHOLD", "WORLD_EVENT", "ATONEMENT_SHRINE"]

## Ink per service kind: the compass shows a service in it, and a kind with no icon is drawn in it. None of them is
## the cool blue that means "mine".
const _SERVICE_COLOURS := {
	"MERCHANT": Color(0.96, 0.78, 0.30),
	"MARKET": Color(0.94, 0.55, 0.24),
	"INN": Color(0.58, 0.80, 0.40),
	"TEMPLE": Color(0.96, 0.95, 0.88),
	"GUARD": Color(0.86, 0.30, 0.28),
	"WARD_STONE": Color(0.72, 0.58, 0.96),
	"TOWN": Color(0.78, 0.60, 0.37),
	"POST_OFFICE": Color(0.89, 0.84, 0.72),
	"BESTIA_CENTER": Color(0.93, 0.52, 0.66),
	"EMPYRITE_SEED": Color(1.0, 0.90, 0.55),
	"STRONGHOLD": Color(0.95, 0.72, 0.12),
	"WORLD_EVENT": Color(0.92, 0.36, 0.62),
	"ATONEMENT_SHRINE": Color(0.90, 0.88, 1.0),
}

## The picture per service kind. A kind with none - one the server added since - is drawn as a plain coin in its
## ink.
##
## Drawn by this view rather than baked into the tile as a town's symbol is at the atlas levels, because a service is
## live: a baked icon would outlive the building it marks.
const _SERVICE_ICONS := {
	"MERCHANT": preload("res://Game/UI/Map/Icons/service_merchant.png"),
	"MARKET": preload("res://Game/UI/Map/Icons/service_market.png"),
	"INN": preload("res://Game/UI/Map/Icons/service_inn.png"),
	"TEMPLE": preload("res://Game/UI/Map/Icons/service_temple.png"),
	"GUARD": preload("res://Game/UI/Map/Icons/service_guard.png"),
	"WARD_STONE": preload("res://Game/UI/Map/Icons/service_ward_stone.png"),
	"TOWN": preload("res://Game/UI/Map/Icons/service_town.png"),
	"POST_OFFICE": preload("res://Game/UI/Map/Icons/service_post_office.png"),
	"BESTIA_CENTER": preload("res://Game/UI/Map/Icons/service_bestia_center.png"),
	"EMPYRITE_SEED": preload("res://Game/UI/Map/Icons/service_empyrite_seed.png"),
	"STRONGHOLD": preload("res://Game/UI/Map/Icons/service_stronghold.png"),
	"WORLD_EVENT": preload("res://Game/UI/Map/Icons/service_world_event.png"),
	"ATONEMENT_SHRINE": preload("res://Game/UI/Map/Icons/service_atonement_shrine.png"),
}

## Edge of a service icon on screen, in pixels.
const SERVICE_ICON_PIXELS := 16.0

## The point of an icon that sits on the spot it marks, in fractions of its size: most are centred on it.
const _ICON_CENTRE := Vector2(0.5, 0.5)

## The coin drawn in place of a missing icon, as a fraction of [constant SERVICE_ICON_PIXELS], with the dark rim
## drawn under it so it reads over any tile.
const _SERVICE_COIN_RADIUS := 0.28
const _SERVICE_RIM := 1.5

## The ring around the selected service, in the selected label's ink.
const _SERVICE_SELECTED_GAP := 2.5

## How much of a closed service's ink is left. Dimmed rather than hidden: a baker that is shut is still where
## the bakery is, and a player planning a trip wants to know that.
const _SERVICE_CLOSED_ALPHA := 0.4

## The coarsest level the server lists services at, landmarks aside. Below it the server draws a town plan, above it an
## atlas in which a town is one symbol.
const _SERVICES_MAX_LEVEL := 3

## The coarsest level sites have their names written out at. Further out a pointer resting on the symbol says it.
const _SITE_NAMES_MAX_LEVEL := 3

## How long the view takes from one zoom level to the next.
const _ZOOM_SECONDS := 0.15

## Player and companions are drawn anew once they have moved this many pixels.
const _MARKER_STEP_PIXELS := 0.25

## How far ahead of its due time a tile's services may be re-asked for.
##
## A tile is confirmed a moment after the question went out, and the next one goes exactly one interval after that
## question - so without some slack it finds the tile a few milliseconds short of stale and waits a second interval.
const _SERVICES_SLACK_MSEC := 1000

## The grid: a firm line round each [constant GridRef.SQUARE_METRES] square, a faint one per kilometre where
## those are far enough apart to read, and the squares' names along the top and left edges.
const _GRID_INK := Color(0.15, 0.11, 0.08, 0.55)
const _GRID_KM_INK := Color(0.15, 0.11, 0.08, 0.22)
const _GRID_KM_MIN_PIXELS := 48.0
const _GRID_LABEL_SIZE := 12

## A search result's marker: a ring with a cross through it, in the selected label's ink.
const _PIN_RADIUS := 7.0

## The GM layer's tint per mana tier, calm to burn: clear while calm, then warmer and stronger as it rises.
const _GM_TIER_COLOURS: Array[Color] = [
	Color(0.0, 0.0, 0.0, 0.0),
	Color(0.95, 0.95, 0.55, 0.2),
	Color(0.95, 0.85, 0.3, 0.3),
	Color(0.95, 0.6, 0.2, 0.35),
	Color(0.9, 0.35, 0.15, 0.4),
	Color(0.85, 0.1, 0.1, 0.45),
	Color(0.8, 0.1, 0.6, 0.5),
	Color(0.55, 0.1, 0.9, 0.55),
]
const _GM_BORDER := Color(0.2, 0.9, 0.95, 0.8)

## The Withering's corruption over a GM layer cell, at full strength; fainter where the cell is less corrupted.
const _GM_CORRUPTION := Color(0.42, 0.46, 0.3, 0.75)

## Below this many pixels a cell is too small to carry its density as a number.
const _GM_NUMBER_MIN_PIXELS := 36.0

## The player picked a place on the map. Carries the whole entry - see [method MapSource.places_at] - so a
## listener can put it on the compass without asking anything back.
signal place_selected(place: Dictionary)

## The player picked a service on the map, or the selected one went away - an empty [param service] says
## that. Carries the whole entry, as [method MapSource.services_at] returns it.
##
## "Went away" covers a refresh that no longer lists it - its building has been knocked down - the player
## hiding its kind, and the player picking a place instead.
signal service_selected(service: Dictionary)

## The player shift-right-clicked ground at [param at] world metres, asking for a mark there.
##
## Reported rather than acted on: this control draws a map and does not own the marks, so what a request
## for one becomes - a popup, a name, a stored entry - belongs to whoever wired the two together.
signal mark_requested(at: Vector2)

## The player clicked something on the map, outside route mode: [param hit] is [method hit_at]'s answer, and
## [param at] where the click was, in this control's pixels. The overlay answers with its context card.
signal context_requested(hit: Dictionary, at: Vector2)

## A plain left click outside route mode. It does nothing on the map; it closes whatever card is open.
signal dismissed

## The player clicked a view that does not pan - the minimap - at [param at] world metres.
signal pointed(at: Vector2)

## The drafted stops changed; see [member draft].
signal draft_changed

## Metres per pixel at rest is 2^level, so 0 is one metre to the pixel and 7 - the coarsest the server serves - is 128.
@export var level: int = 2

## Whether the wheel zooms and dragging pans. False for the minimap, which follows the player instead.
@export var interactive: bool = false

## Whether the centre tracks the player. True for the minimap; the overlay sets it once when it opens.
@export var follow_player: bool = false

## Whether to mark which way north is. True for the minimap, false for the overlay.
##
## Not because the overlay is any less north-up - it is the same drawing - but because it is large enough to
## carry its own labelled ground, while the minimap is a 168 pixel window with nothing in it to say which way
## it is held.
@export var show_north: bool = false

## Whether this view may send the player off - from its context card, a right click or a drafted route. The
## overlay's; a click on the minimap opens the overlay there instead, see [signal pointed].
@export var can_travel: bool = false

## Whether a click adds a stop to [member draft] rather than asking about what is there. Set by the overlay's
## route button; the minimap never plans.
var route_mode: bool = false:
	set(value):
		route_mode = value
		queue_redraw()

## Whether a walk to a single clicked point is drawn as a route. Off on the minimap, which is too small for a
## line and pin for every click; there only a real route (several stops, or a saved one) is shown.
@export var show_plain_walks: bool = true

## Size of the markers - entities, pins, stops - as a multiple of [constant _MARKER_ICON_PIXELS].
##
## Exported for the same reason the zoom is: each view picks the size that suits it. A value other than 2 draws
## the icons at a size they were not made for, which blurs them.
@export_range(0.25, 4.0, 0.05, "or_greater") var marker_scale: float = 1.0:
	set(value):
		marker_scale = value
		queue_redraw()

## How old what stands on a tile may get before this view asks again, in seconds.
##
## Per view because the answer is: the overlay is being read and wants a building that burned down a minute
## ago gone from it, the minimap is glanced at and can wait a couple.
@export var services_refresh_seconds: float = 120.0

## What the player has switched off in the legend: service kinds, and the groups of [constant MapSites.GROUPS]. Filters
## both what is drawn and what a click can hit.
var hidden_kinds: Array[String] = []:
	set(value):
		hidden_kinds = value
		if not _selected_service.is_empty() and _text_of(_selected_service, "kind") in value:
			_deselect_service()
		queue_redraw()

## Whether the grid squares are drawn over the map.
var show_grid: bool = false:
	set(value):
		show_grid = value
		queue_redraw()

## A point the player searched for, in world metres, marked until the next search; null for none.
var pin: Variant = null:
	set(value):
		pin = value
		queue_redraw()

## A GM's view of the mana field and the event director; null, or a layer of width 0, draws nothing.
var gm_mana_layer: GmManaLayerSMSG = null:
	set(value):
		gm_mana_layer = value
		queue_redraw()

## Where the player's own marker is drawn, and what [member follow_player] follows.
var entity_manager: Node = null

var source: MapSource = null

## Centre of the view in world metres.
var centre := Vector2.ZERO

## The levels the server has tiles for, finest first. The zoom rests on these and steps from one to the next.
var _levels: Array[int] = [0, 1, 2, 3, 4, 5, 6, 7]
var _metres_per_voxel: float = 1.0

## Tile edge in pixels, from [code]/meta[/code]. Read rather than assumed: it sets both the metres a tile
## spans and the rectangle one is drawn into, so a server that changed it would otherwise misplace every tile
## rather than fail.
var _tile_pixels: int = 256

## World extent in metres, or zero before [code]/meta[/code] answers. Zero means "do not clamp" - an
## unclamped map is a worse map, but a map, and a wrong extent would be an empty one.
var _world_width: float = 0.0
var _world_height: float = 0.0

## The zoom under way: how much of it is done, the level the view left and the scale it started at as a power of two,
## and the point of the world that stays under one point of the screen meanwhile.
var _zoom_done := 1.0
var _zoom_from_level := 0
var _zoom_from_scale := 0.0
var _zoom_world := Vector2.ZERO
var _zoom_screen := Vector2.ZERO

## What moves by itself on the map, as it was last drawn; see [method _moving_marks].
var _marks_drawn: Array = []

var _dragging := false

## The drafted stop being dragged in route mode, or -1.
var _dragging_stop := -1

## What the pointer rests on, as the lines of its hover card (the first is the title), and where the pointer is;
## no lines while it rests on nothing.
var _hover_lines: Array[String] = []
var _hover_at := Vector2.ZERO
## Where the hover card is drawn: a layer of its own over everything in the view, the context card included.
var _hover_layer: Control

## Whether the pointer moved between press and release. What separates a click from the end of a pan.
var _dragged := false
## The release after a double click's second press: it ends the double click and is no click of its own.
var _swallow_release := false
## Whether the last click took the view a level closer.
var _click_zoomed := false

## The symbols and names of this level, and what they were worked out from; see [method _current_layout].
var _layout: MapLayout = null
var _layout_basis: Array = []

## The markers of this level with their extent in world metres, as [code]{marker, style, box}[/code], broad shapes first.
var _areas: Array[Dictionary] = []

## The spots of the last frame: a click can only reach what the player sees.
var _spots_shown: Array[MapLayout.Spot] = []

## The tiles of this level that had ground drawn on the last frame. Names stay off the fog.
var _ground_shown: Dictionary[Vector2i, bool] = {}

## The selected place, or empty. Shown at every zoom, also where the server does not list it.
var _selected_place: Dictionary = {}

## The selected service, or empty. Replaced by the fresh copy whenever its tile is answered again.
var _selected_service: Dictionary = {}

## Tiles whose services were confirmed before this are re-asked for, however recently. Moved by
## [method revalidate_services].
var _services_since_msec: int = 0

## When this view last said what it shows, so [method _process] can have a still map ask again.
var _asked_msec: int = 0

## The spaced-out font of the region names, by point size.
var _lettering: Dictionary[int, FontVariation] = {}

## The player's own marks, or null for a view that does not show them. Assigned rather than fetched so
## that both views share one set without this knowing where it is stored.
var marks: MapMarks = null

## Which of the player's entities an order on this map goes to; 0 for the one being driven.
var order_entity_id: int = 0

## Stops drafted for the next order, in world metres, sent together by [method send_draft].
var draft: Array[Vector2] = []

## Where a journey of one of the player's entities last gave up, by entity id, in world metres; shown until it
## sets off again.
var _failed_at: Dictionary[int, Vector2] = {}


func _ready() -> void:
	clip_contents = true
	_hover_layer = Control.new()
	_hover_layer.mouse_filter = Control.MOUSE_FILTER_IGNORE
	_hover_layer.z_index = 1
	_hover_layer.set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
	_hover_layer.draw.connect(_draw_hover)
	add_child(_hover_layer, false, Node.INTERNAL_MODE_BACK)


func setup(map_source: MapSource, entities: Node) -> void:
	source = map_source
	entity_manager = entities

	source.tile_ready.connect(_redraw_if_near)
	source.tile_absent.connect(_redraw_if_near)
	source.habitat_ready.connect(_redraw_if_near)
	source.habitat_species_changed.connect(func(_species_id: int) -> void: queue_redraw())
	source.regions_changed.connect(queue_redraw)
	source.layers_changed.connect(_on_layers_changed)
	source.meta_ready.connect(_on_meta_ready)
	entities.journey_changed.connect(_on_journey_changed)
	ConnectionManager.on(JourneyEndedSMSG).connect(_on_journey_ended)
	entities.detection_changed.connect(_on_detection_changed)
	entities.marked_prey_changed.connect(_on_marked_prey_changed)

	if not source.meta.is_empty():
		_on_meta_ready(source.meta)


func _on_meta_ready(meta: Dictionary) -> void:
	_levels = MapSource.levels_of(meta)
	_metres_per_voxel = float(meta.get("metresPerVoxel", 1.0))
	_tile_pixels = maxi(int(meta.get("tileSize", 256)), 1)
	_world_width = float(meta.get("worldWidthMetres", 0.0))
	_world_height = float(meta.get("worldHeightMetres", 0.0))
	go_to_level(level)
	_clamp_centre()


## Jumps to the level nearest [param to_level] that has tiles.
##
## What a caller opening a view should use rather than assigning [member level] itself: which levels exist
## is the server's choice, so a fixed number is a request and not a fact.
func go_to_level(to_level: int) -> void:
	level = MapSource.nearest_level(_levels, to_level)
	_zoom_done = 1.0
	queue_redraw()


## Re-asks for the services of every tile in view from now on, however recently they were confirmed.
##
## What opening the overlay calls: it is the moment the player is about to read the map, and the last answer
## for this ground may be from before they walked away from it.
func revalidate_services() -> void:
	_services_since_msec = Time.get_ticks_msec()
	queue_redraw()


## Asks the source, in the background, for the tiles this view would draw if it were centred on the player and
## [param extent_pixels] across, with a tile of margin. Nearest the player first.
##
## For a view that is not on screen: it is what lets the overlay open onto a finished map. Returns the tile the
## player stands on at this level, or null when there is no player or no meta yet and nothing was asked.
func prefetch_around_player(extent_pixels: Vector2) -> Variant:
	var at: Variant = player_metres()
	if source == null or source.meta.is_empty() or at == null:
		return null

	var home := _tile_at(at)
	var window := _window_of(level, at, extent_pixels * _level_metres()).grow(1).intersection(_all_tiles(level))
	var wanted: Array[Vector2i] = []
	for ty in range(window.position.y, window.end.y):
		for tx in range(window.position.x, window.end.x):
			wanted.append(Vector2i(tx, ty))

	wanted.sort_custom(func(a: Vector2i, b: Vector2i) -> bool:
		return a.distance_squared_to(home) < b.distance_squared_to(home)
	)
	source.prefetch(level, wanted)
	return home


## Whether this view draws services at its current zoom, beside the landmarks it always draws.
func draws_services() -> bool:
	return level <= _SERVICES_MAX_LEVEL


## Whether the tiles of this zoom carry a symbol for each town, as the atlas does; closer in the town itself is drawn.
func draws_town_symbols() -> bool:
	return level > _SERVICES_MAX_LEVEL


## Centres on the player, if there is one to centre on.
func centre_on_player() -> void:
	var at: Variant = player_metres()
	if at != null:
		_zoom_done = 1.0
		centre = at
		queue_redraw()


func _process(delta: float) -> void:
	# In the tree, not merely this control's own flag: the minimap's panel hides itself when the player holds
	# no chart, and its view underneath stays `visible`.
	if not is_visible_in_tree():
		return

	if _zoom_done < 1.0:
		_zoom_done = minf(_zoom_done + delta / _ZOOM_SECONDS, 1.0)
		_put_under(_zoom_world, _zoom_screen)
		queue_redraw()

	# The services under a map left open on a standing player go stale with nothing on screen moving.
	if Time.get_ticks_msec() - _asked_msec >= int(services_refresh_seconds * 1000.0):
		_ask()

	if _moving_marks() != _marks_drawn:
		queue_redraw()


## Everything on the map that moves without anyone telling this view, rounded to what shows on screen.
func _moving_marks() -> Array:
	var step := _metres_per_pixel() * _MARKER_STEP_PIXELS
	var at: Variant = player_metres()
	var moving: Array = [
		null if at == null else (at / step).round(), _player_forward().snappedf(0.02), floori(_hour_of_day()),
	]
	for dot in _owned_dots():
		moving.append([dot["slot"], (dot["at"] / step).round()])
	for dots: Array[Vector2] in [_guild_dots(), _party_dots()]:
		moving.append(dots.map(func(dot: Vector2) -> Vector2: return (dot / step).round()))
	return moving


func _draw() -> void:
	# Before the early return, not after it: a view with nothing to draw yet still has to cover the world behind
	# it, or the map spends its first frames as a window onto the terrain.
	draw_rect(Rect2(Vector2.ZERO, size), _FOG)

	_marks_drawn = _moving_marks()
	if follow_player:
		var at: Variant = player_metres()
		if at != null:
			centre = at

	if source == null or source.meta.is_empty():
		return

	_ask()
	_ground_shown.clear()
	if _zoom_done < 1.0:
		_draw_tiles(_zoom_from_level, 1.0)
	_draw_tiles(level, _arrived())

	_draw_border()
	_draw_gm_mana_layer()
	if show_grid:
		var half := size * 0.5 * _metres_per_pixel()
		_draw_grid(centre.x - half.x, centre.x + half.x, centre.y - half.y, centre.y + half.y)

	var layout := _current_layout()
	_draw_areas()
	_draw_layout(layout)
	_draw_marks()
	_draw_journeys()
	_draw_draft()
	_draw_failures()
	# The guild under the party, and both under the player's own: the closer the bond, the more an overlap
	# should show it.
	_draw_dots(_guild_dots(), _GUILD_ICON)
	_draw_dots(_party_dots(), _PARTY_ICON)
	_draw_detected()
	_draw_marked_prey()
	_draw_owned_entities()
	_draw_player()
	_draw_pin()
	_draw_north()


## Tells the source what is in view, or will be once the zoom under way is over.
func _ask() -> void:
	if source == null or source.meta.is_empty():
		return

	_asked_msec = Time.get_ticks_msec()
	var middle := centre
	if _zoom_done < 1.0:
		middle = _centre_putting(_zoom_world, _zoom_screen, _level_metres())
	var confirmed_since := maxi(
		_asked_msec - int(services_refresh_seconds * 1000.0) + _SERVICES_SLACK_MSEC, _services_since_msec
	)
	source.show(self, level, _window_of(level, middle, size * _level_metres()), _tile_at(middle), confirmed_since)


## The tiles of [param of_level] within [param extent] metres round [param middle], of those the world has.
##
## The world wraps and the server folds a tile outside it back onto a real one, so without the limit the same ground
## would be drawn once per world width.
func _window_of(of_level: int, middle: Vector2, extent: Vector2) -> Rect2i:
	var span := _tile_pixels * pow(2.0, of_level)
	var first := Vector2i(((middle - extent * 0.5) / span).floor())
	var last := Vector2i(((middle + extent * 0.5) / span).floor())
	return Rect2i(first, last - first + Vector2i.ONE).intersection(_all_tiles(of_level))


func _all_tiles(of_level: int) -> Rect2i:
	var span := _tile_pixels * pow(2.0, of_level)
	return Rect2i(0, 0, maxi(ceili(_world_width / span), 1), maxi(ceili(_world_height / span), 1))


## Draws the ground of [param of_level], which is this view's own or the one a zoom is leaving. While the own one is
## still fading in, what it lacks is left to the other underneath.
func _draw_tiles(of_level: int, opacity: float) -> void:
	var span := _tile_pixels * pow(2.0, of_level)
	var window := _window_of(of_level, centre, size * _metres_per_pixel())
	for ty in range(window.position.y, window.end.y):
		for tx in range(window.position.x, window.end.x):
			var key := MapSource.key_of(of_level, tx, ty)
			if source.is_absent(key):
				continue

			# World y grows north and screen y grows down, so the top edge of a tile is its ty+1 boundary.
			var corner := _to_screen(Vector2(tx * span, (ty + 1) * span))
			var box := Rect2(corner, Vector2.ONE * span / _metres_per_pixel())
			# Nothing is read from disk for the level a zoom leaves, which is only here for the fade.
			var texture := source.picture(key) if of_level == level else source.picture_in_memory(key)
			var has_ground := texture != null or opacity < 1.0
			if texture != null:
				draw_texture_rect(texture, box, false, Color(1.0, 1.0, 1.0, opacity))
			elif opacity >= 1.0:
				has_ground = _draw_stand_in(of_level, tx, ty, box)

			if of_level == level and has_ground:
				_ground_shown[Vector2i(tx, ty)] = true
				_draw_habitat(key, box)


## Fills [param box], whose own tile is not here, with the same ground from the levels that are: a coarser tile
## enlarged, and the finer ones shrunk over it. Returns whether there was any.
func _draw_stand_in(of_level: int, tx: int, ty: int, box: Rect2) -> bool:
	var drew := false
	for coarser in _levels:
		var up := coarser - of_level
		if up <= 0:
			continue
		var texture := source.picture(MapSource.key_of(coarser, tx >> up, ty >> up))
		if texture == null:
			continue

		# Which of the ancestor's (2^up)² parts this tile is. Image rows run north to south and world y runs
		# south to north, so the row is counted down from the ancestor's northern edge.
		var within := (1 << up) - 1
		var part := float(_tile_pixels) / float(1 << up)
		var region := Rect2((tx & within) * part, (within - (ty & within)) * part, part, part)
		draw_texture_rect_region(texture, box, region)
		drew = true
		break

	var at := _levels.find(of_level)
	if at <= 0:
		return drew
	var finer: int = _levels[at - 1]
	var each := 1 << (of_level - finer)
	for row in each:
		for column in each:
			var texture := source.picture_in_memory(MapSource.key_of(finer, tx * each + column, ty * each + row))
			if texture != null:
				var edge := box.size / each
				draw_texture_rect(texture, Rect2(box.position + Vector2(column, each - 1 - row) * edge, edge), false)
				drew = true
	return drew


## The sheet's margin: a band of paper round the world, ruled at the world's edge and again at its own.
##
## Drawn by the view rather than left to the tiles. The last tile along an axis runs past the world, and its
## void is painted as paper - which gave the north and east edges a border of whatever width the overshoot
## happened to be, and the south and west edges, where the world starts on a tile boundary, none at all. So
## everything outside the margin is covered back to the panel's colour, which also trims that overshoot, and the
## margin is then laid the same width on all four sides.
func _draw_border() -> void:
	if _world_width <= 0.0 or _world_height <= 0.0:
		return

	var width := _BORDER_PIXELS if interactive else _BORDER_PIXELS_SMALL
	var north_west := _to_screen(Vector2(0.0, _world_height))
	var south_east := _to_screen(Vector2(_world_width, 0.0))
	var inner := Rect2(north_west, south_east - north_west)
	var outer := inner.grow(width)

	# Covered in four bands round the margin rather than one rectangle with a hole, which Godot cannot draw.
	var left := clampf(outer.position.x, 0.0, size.x)
	var right := clampf(outer.end.x, 0.0, size.x)
	var top := clampf(outer.position.y, 0.0, size.y)
	var bottom := clampf(outer.end.y, 0.0, size.y)
	draw_rect(Rect2(0.0, 0.0, size.x, top), _FOG)
	draw_rect(Rect2(0.0, bottom, size.x, size.y - bottom), _FOG)
	draw_rect(Rect2(0.0, top, left, bottom - top), _FOG)
	draw_rect(Rect2(right, top, size.x - right, bottom - top), _FOG)

	draw_rect(Rect2(outer.position.x, outer.position.y, outer.size.x, width), _PAPER)
	draw_rect(Rect2(outer.position.x, inner.end.y, outer.size.x, width), _PAPER)
	draw_rect(Rect2(outer.position.x, inner.position.y, width, inner.size.y), _PAPER)
	draw_rect(Rect2(inner.end.x, inner.position.y, width, inner.size.y), _PAPER)

	draw_rect(inner, _BORDER_INK, false, 2.0)
	draw_rect(outer, _BORDER_INK, false, 1.0)


## Lines between [param west]..[param east] and [param south]..[param north] world metres, clipped to the
## world, with each square's column letter along the top and row number down the left.
func _draw_grid(west: float, east: float, south: float, north: float) -> void:
	if _world_width <= 0.0 or _world_height <= 0.0:
		return

	var mpp := _metres_per_pixel()
	var left := maxf(west, 0.0)
	var right := minf(east, _world_width)
	var bottom := maxf(south, 0.0)
	var top := minf(north, _world_height)
	var step := 1000.0 if 1000.0 / mpp >= _GRID_KM_MIN_PIXELS else GridRef.SQUARE_METRES

	var x := ceilf(left / step) * step
	while x <= right:
		var square := is_zero_approx(fmod(x, GridRef.SQUARE_METRES))
		draw_line(_to_screen(Vector2(x, bottom)), _to_screen(Vector2(x, top)),
			_GRID_INK if square else _GRID_KM_INK, 1.5 if square else 1.0)
		x += step

	var y := ceilf(bottom / step) * step
	while y <= top:
		var square := is_zero_approx(fmod(y, GridRef.SQUARE_METRES))
		draw_line(_to_screen(Vector2(left, y)), _to_screen(Vector2(right, y)),
			_GRID_INK if square else _GRID_KM_INK, 1.5 if square else 1.0)
		y += step

	var font := get_theme_default_font()
	if font == null:
		return

	var column := floori(left / GridRef.SQUARE_METRES)
	while column * GridRef.SQUARE_METRES < right:
		var middle := clampf((column + 0.5) * GridRef.SQUARE_METRES, left, right)
		var text := GridRef.column_name(column)
		var width := font.get_string_size(text, HORIZONTAL_ALIGNMENT_LEFT, -1, _GRID_LABEL_SIZE).x
		var at := Vector2(_to_screen(Vector2(middle, 0.0)).x - width * 0.5, font.get_ascent(_GRID_LABEL_SIZE) + 4.0)
		_draw_haloed(font, at, text, _GRID_LABEL_SIZE, _LABEL_COLOUR)
		column += 1

	var row := floori(bottom / GridRef.SQUARE_METRES)
	while row * GridRef.SQUARE_METRES < top:
		var middle := clampf((row + 0.5) * GridRef.SQUARE_METRES, bottom, top)
		var at := Vector2(4.0, _to_screen(Vector2(0.0, middle)).y + font.get_ascent(_GRID_LABEL_SIZE) * 0.5)
		_draw_haloed(font, at, str(row + 1), _GRID_LABEL_SIZE, _LABEL_COLOUR)
		row += 1


## The GM layer: each mana cell tinted by its tier, province borders, the running events and the director's state
## per province. Under the names and marks, which stay readable.
func _draw_gm_mana_layer() -> void:
	var layer := gm_mana_layer
	if layer == null or layer.Width == 0:
		return

	var cell := layer.CellMetres
	var cell_pixels := cell / _metres_per_pixel()
	var font := get_theme_default_font()
	@warning_ignore("integer_division")
	var rows := layer.Density.size() / layer.Width
	for i in layer.Density.size():
		var column := i % layer.Width
		@warning_ignore("integer_division")
		var row := i / layer.Width
		var south_west := layer.SouthWest + Vector2(column, row) * cell
		var corner := _to_screen(south_west + Vector2(0.0, cell))
		draw_rect(Rect2(corner, Vector2(cell_pixels, cell_pixels)), _GM_TIER_COLOURS[layer.Tier[i]])
		if i < layer.Corruption.size() and layer.Corruption[i] > 0.0:
			draw_rect(Rect2(corner, Vector2(cell_pixels, cell_pixels)), _GM_CORRUPTION * Color(1, 1, 1, layer.Corruption[i]))

		var province := layer.Province[i]
		if column + 1 < layer.Width and layer.Province[i + 1] != province:
			draw_line(corner + Vector2(cell_pixels, 0.0), corner + Vector2(cell_pixels, cell_pixels), _GM_BORDER, 2.0)
		if row + 1 < rows and layer.Province[i + layer.Width] != province:
			draw_line(corner, corner + Vector2(cell_pixels, 0.0), _GM_BORDER, 2.0)
		if cell_pixels >= _GM_NUMBER_MIN_PIXELS:
			var number := "%.2f" % layer.Density[i]
			_draw_haloed(font, corner + Vector2(3.0, cell_pixels * 0.5), number, _GRID_LABEL_SIZE, _LABEL_COLOUR)

	for event: Dictionary in layer.Events:
		var at := _to_screen(Vector2(float(event["x"]), float(event["y"])))
		draw_circle(at, _PIN_RADIUS, _GM_TIER_COLOURS[5].lightened(0.3))
		var label := "#%d %s" % [int(event["instance_id"]), str(event["event_id"])]
		_draw_haloed(font, at + Vector2(_PIN_RADIUS + 3.0, 4.0), label, _GRID_LABEL_SIZE, _LABEL_COLOUR)

	var line := 0
	for province: Dictionary in layer.Provinces:
		var text := "%s: budget %.1f, quiet %d min%s" % [
			str(province["name"]), float(province["budget"]), roundi(float(province["quiet_seconds"]) / 60.0),
			", sanctuary" if province["sanctuary"] else "",
		]
		_draw_haloed(font, Vector2(8.0, 20.0 + line * 16.0), text, _GRID_LABEL_SIZE, _LABEL_COLOUR)
		line += 1


## The outlines of the war zones, protected ground and borders in view.
func _draw_areas() -> void:
	var half := size * 0.5 * _metres_per_pixel()
	var view := Rect2(centre - half, half * 2.0)
	for area in _areas:
		if not view.intersects(area["box"]):
			continue
		if area["marker"].get("radius") != null:
			_draw_marker_circle(area["marker"], area["style"])
		else:
			_draw_marker_polygon(area["marker"]["points"], area["style"])


## The markers of this level by their extent; a shape without one, or with a corner missing, is left out.
func _measured_areas() -> Array[Dictionary]:
	var areas: Array[Dictionary] = []
	for marker: Dictionary in source.markers_at(level):
		var box := Rect2()
		if marker.get("radius") != null:
			var reach := Vector2.ONE * float(marker["radius"])
			box = Rect2(Vector2(float(marker["east"]), float(marker["north"])) - reach, reach * 2.0)
		elif marker.get("points") is Array and marker["points"].size() >= 6:
			var points := _corners_of(marker["points"])
			box = Rect2(points[0], Vector2.ZERO)
			for point in points:
				box = box.expand(point)
		else:
			continue
		areas.append({
			"marker": marker, "style": _MARKER_STYLES.get(_text_of(marker, "style"), _MARKER_STYLE_DEFAULT), "box": box,
		})

	var order := _MARKER_STYLES.keys()
	areas.sort_custom(func(a: Dictionary, b: Dictionary) -> bool:
		var rank_a := order.find(_text_of(a["marker"], "style"))
		var rank_b := order.find(_text_of(b["marker"], "style"))
		return rank_a < rank_b if rank_a != rank_b else _text_of(a["marker"], "id") < _text_of(b["marker"], "id")
	)
	return areas


static func _corners_of(flat: Array) -> PackedVector2Array:
	var points := PackedVector2Array()
	for i in range(0, flat.size() - 1, 2):
		points.append(Vector2(float(flat[i]), float(flat[i + 1])))
	return points


func _draw_marker_circle(marker: Dictionary, style: Dictionary) -> void:
	var at := _to_screen(Vector2(float(marker["east"]), float(marker["north"])))
	var radius := maxf(float(marker["radius"]) / _metres_per_pixel(), _PIN_RADIUS)
	var ink: Color = style["ink"]
	if float(style["fill"]) > 0.0:
		draw_circle(at, radius, Color(ink, float(style["fill"])))
	var width := float(style["width"])
	draw_arc(at, radius, 0.0, TAU, 64, _MARKER_OUTLINE, width + 2.0, true)
	draw_arc(at, radius, 0.0, TAU, 64, ink, width, true)


## [param flat] is [code][east0, north0, east1, north1, ...][/code], closed back to its first point.
func _draw_marker_polygon(flat: Array, style: Dictionary) -> void:
	var outline := PackedVector2Array()
	for corner in _corners_of(flat):
		outline.append(_to_screen(corner))

	var ink: Color = style["ink"]
	if float(style["fill"]) > 0.0:
		draw_colored_polygon(outline, Color(ink, float(style["fill"])))
	outline.append(outline[0])
	draw_polyline(outline, ink, float(style["width"]), true)


## The marker under [param at], or an empty one: inside a filled one or a circle, and by its line for a mere border,
## which would otherwise answer everywhere.
func _area_under(at: Vector2) -> Dictionary:
	var world := _to_world(at)
	var by_line := _BORDER_HIT_PIXELS * _metres_per_pixel()
	for i in range(_areas.size() - 1, -1, -1):
		var area := _areas[i]
		var marker: Dictionary = area["marker"]
		if not (area["box"] as Rect2).grow(by_line).has_point(world):
			continue
		if marker.get("radius") != null:
			if world.distance_to(Vector2(float(marker["east"]), float(marker["north"]))) <= float(marker["radius"]):
				return marker
			continue

		var corners := _corners_of(marker["points"])
		if float(area["style"]["fill"]) > 0.0:
			if Geometry2D.is_point_in_polygon(world, corners):
				return marker
			continue
		for corner in corners.size():
			var next := corners[(corner + 1) % corners.size()]
			if Geometry2D.get_closest_point_to_segment(world, corners[corner], next).distance_to(world) <= by_line:
				return marker
	return {}


## What a marker is called: its own name, or for one without what it marks. Empty for a border without a name.
func area_label(marker: Dictionary) -> String:
	var named := _text_of(marker, "label")
	if not named.is_empty():
		return tr("MAP_PROVINCE_NAME") % named if _text_of(marker, "style") == "PROVINCE" else named
	var key := "MAP_AREA_" + _text_of(marker, "style")
	var text := tr(key)
	return "" if text == key else text


func _draw_pin() -> void:
	if pin == null:
		return

	draw_icon(self, _SEARCH_ICON, _to_screen(pin), _marker_pixels(), _SEARCH_ANCHOR)


## [param world] metres as a grid reference with a cell no finer than a pixel at this zoom. Empty before
## [code]/meta[/code] has said how big the world is.
func grid_ref_of(world: Vector2) -> String:
	if _world_width <= 0.0 or _world_height <= 0.0:
		return ""

	var digits := clampi(GridRef.MAX_DIGITS - ceili(log(_level_metres()) / log(10.0)), 1, GridRef.MAX_DIGITS)
	return GridRef.format(world.x, world.y, _world_width, _world_height, digits)


## The point under the mouse in world metres, or null while it is off this view.
func world_under_mouse() -> Variant:
	var at := get_local_mouse_position()
	if not Rect2(Vector2.ZERO, size).has_point(at):
		return null
	return _to_world(at)


## The services known in [param settlement], without the kinds switched off.
func services_of_settlement(settlement: String) -> Array:
	return source.services_at(level).filter(func(service: Dictionary) -> bool:
		return _text_of(service, "settlement") == settlement and _text_of(service, "kind") not in hidden_kinds
	)


## World width and height in metres, or zero before [code]/meta[/code].
func world_size() -> Vector2:
	return Vector2(_world_width, _world_height)


## Moves the view to [param world] metres and stops following the player.
func centre_on(world: Vector2) -> void:
	_zoom_done = 1.0
	centre = world
	follow_player = false
	_clamp_centre()
	queue_redraw()


## The species the player is hunting, over the tile it lives on. Under the names and marks, which stay readable.
func _draw_habitat(key: String, box: Rect2) -> void:
	var overlay := source.habitat_of(key) if source.habitat_species != 0 else null
	if overlay != null:
		draw_texture_rect(overlay, box, false)


## A left click that was not a pan: in route mode a stop, and on an icon that stands for several services a step
## closer to them, or the list of them where there is no closer. Else it only closes the open card.
func _on_click(at: Vector2) -> void:
	if route_mode:
		var stop := hit_at(at)
		if not stop.is_empty():
			add_stop(stop["world"])
		return

	dismissed.emit()
	_click_zoomed = false
	var hit := hit_at(at)
	if hit.get("kind") == "group":
		if level > _levels[0]:
			_click_zoomed = true
			_zoom(-1, at)
		else:
			context_requested.emit(hit, at)


## A double click: go there at once, to the middle of whatever is under it. Fog is no destination, and two quick
## clicks on a group are two steps closer rather than an order.
func _on_double_click(at: Vector2) -> void:
	if _click_zoomed:
		_on_click(at)
		return

	dismissed.emit()
	var hit := hit_at(at)
	if not hit.is_empty():
		travel_to(hit["world"])


## A right click: a card about what is there, or with Shift, mark the ground. In route mode it takes away the
## stop under it instead.
##
## A place or service is selected too, which puts it on the compass. Fog answers nothing: the server refuses it
## as a destination anyway, and a card about ground nobody charted would have nothing to say.
func _on_right_click(at: Vector2) -> void:
	if route_mode:
		var stop := _stop_at(at)
		if stop >= 0:
			draft.remove_at(stop)
			draft_changed.emit()
			queue_redraw()
		return

	var hit := hit_at(at)
	if hit.is_empty():
		dismissed.emit()
		return
	if Input.is_key_pressed(KEY_SHIFT):
		mark_requested.emit(hit["world"])
		return

	match hit["kind"]:
		"place":
			select_place(hit["entry"])
		"service":
			select_service(hit["entry"])
	context_requested.emit(hit, at)


## What is under [param at], nearest and most specific first, as
## [code]{kind, world, entry, index, members}[/code]: [code]kind[/code] is mark, bestia, place, service, group or
## ground; [code]world[/code] the point in world metres - the thing's own position, so a click near a town means the
## town; [code]entry[/code] the mark, place or service; [code]index[/code] the mark's, in [member marks];
## [code]members[/code] the services of a group. Empty over fog.
func hit_at(at: Vector2) -> Dictionary:
	var world := _to_world(at)
	if source != null and source.is_absent(_key_at(world)):
		return {}

	if marks != null:
		var mark := marks.nearest(world, _PLACE_HIT_RADIUS * _metres_per_pixel())
		if mark >= 0:
			var entry: Dictionary = marks.all()[mark]
			return {"kind": "mark", "world": Vector2(float(entry["x"]), float(entry["y"])), "entry": entry, "index": mark}

	for dot in _owned_dots():
		if _to_screen(dot["at"]).distance_to(at) < _PLACE_HIT_RADIUS:
			return {"kind": "bestia", "world": dot["at"], "entry": dot}

	var spot := _spot_under(at)
	if spot == null:
		return {"kind": "ground", "world": world}
	if spot.members.size() > 1:
		return {"kind": "group", "world": MapLayout.middle_of(spot.members), "entry": spot.entry, "members": spot.members}
	return {
		"kind": "service" if spot.role == MapLayout.Role.SERVICE else "place",
		"world": _position_of(spot.entry),
		"entry": spot.entry,
	}


## Index of the drafted stop under [param at], or -1.
func _stop_at(at: Vector2) -> int:
	for i in draft.size():
		if _to_screen(draft[i]).distance_to(at) < _PLACE_HIT_RADIUS:
			return i
	return -1


## Makes [param place] the one selected thing on the map. One selection across places and services: with a town and a
## shop both highlighted, which of them an order goes to would be a guess.
func select_place(place: Dictionary) -> void:
	_deselect_service()
	_selected_place = place
	place_selected.emit(place)
	queue_redraw()


func select_service(service: Dictionary) -> void:
	_selected_place = {}
	_selected_service = service
	service_selected.emit(service)
	queue_redraw()


func _deselect_service() -> void:
	if _selected_service.is_empty():
		return

	_selected_service = {}
	service_selected.emit({})
	queue_redraw()


## Drops the selected service once its tile no longer lists it.
##
## Judged by where the service stands rather than by which key was asked: the minimap and the overlay list
## the same service under tiles of different levels, and whichever of them hears first that it is gone should
## be enough to let go of it.
func _on_layers_changed(keys: Array[String]) -> void:
	for key in keys:
		if _selected_service.is_empty() or not _tile_holds(key, _position_of(_selected_service)):
			continue
		if int(key.get_slice("/", 0)) > _SERVICES_MAX_LEVEL and _text_of(_selected_service, "kind") not in LANDMARK_KINDS:
			continue

		var identity := MapSource.service_identity(_selected_service)
		var fresh := {}
		for service: Dictionary in source.services_on(key):
			if MapSource.service_identity(service) == identity:
				fresh = service
		if fresh.is_empty():
			_deselect_service()
		else:
			_selected_service = fresh
			queue_redraw()

	for key in keys:
		_redraw_if_near(key)


## Draws again when the tile [param key] is in view or next to it, from where a name may still reach in. The source
## fetches for the other view and for later as well.
func _redraw_if_near(key: String) -> void:
	var parts := key.split("/")
	var span := _tile_pixels * pow(2.0, int(parts[0]))
	var tile := Rect2(Vector2(int(parts[1]), int(parts[2])) * span, Vector2.ONE * span)
	var extent := size * _metres_per_pixel()
	if Rect2(centre - extent * 0.5, extent).grow(span).intersects(tile):
		queue_redraw()


## Whether the tile [param key] names - at its own level, not this view's - covers [param world].
func _tile_holds(key: String, world: Vector2) -> bool:
	var parts := key.split("/")
	if parts.size() != 3:
		return false

	var span := _tile_pixels * pow(2.0, int(parts[0]))
	return floori(world.x / span) == int(parts[1]) and floori(world.y / span) == int(parts[2])


static func _position_of(entry: Dictionary) -> Vector2:
	return Vector2(float(entry.get("x", 0.0)), float(entry.get("y", 0.0)))


## Sends the entity orders go to straight to a point on the map, if this view is one that may and the world has
## said how big a voxel is. Any draft is dropped: a plain click is an order of its own.
##
## The [code]/meta[/code] check is not belt and braces: [member _metres_per_voxel] defaults to one, and a
## click landing before the answer would convert the destination against a guess. The map is nothing but fog
## until meta arrives, so there is nothing worth clicking on either.
##
## The walk is a journey the server plans and keeps walking, however far and whoever the player looks at next.
func travel_to(at: Vector2) -> void:
	if not can_travel or source == null or source.meta.is_empty():
		return

	_clear_draft_silently()
	_send([at])


## Sends the drafted stops as one journey, and starts a fresh draft.
func send_draft() -> void:
	if draft.is_empty():
		return

	var stops := draft.duplicate()
	_clear_draft_silently()
	_send(stops)


func clear_draft() -> void:
	_clear_draft_silently()
	draft_changed.emit()
	queue_redraw()


func _clear_draft_silently() -> void:
	draft.clear()


func add_stop(at: Vector2) -> void:
	draft.append(at)
	draft_changed.emit()
	queue_redraw()


func _send(stops: Array[Vector2]) -> void:
	var entity := order_entity()
	if entity == null:
		return

	MovementPilot.cancel_for(entity.entity_id)
	MoveRequests.send_on_journey(entity.entity_id, _waypoints_of(stops, entity))


## [param stops] in world metres as the server takes waypoints, for the entity orders go to.
func waypoints_of(stops: Array[Vector2]) -> Array[Vector3]:
	var entity := order_entity()
	if entity == null:
		var none: Array[Vector3] = []
		return none
	return _waypoints_of(stops, entity)


## Where the entity orders go to stands, in world metres, or null when there is none.
func order_entity_metres() -> Variant:
	var entity := order_entity()
	if entity == null:
		return null
	return _metres_of(entity)


## Metres to tiles, the exact inverse of [method _metres_of]. The map's northing is the entity's z, hence the y
## here landing in z there. The height is the entity's own; the server finds the ground's.
func _waypoints_of(stops: Array[Vector2], entity: Entity) -> Array[Vector3]:
	var height: float = entity.get_logical_position().y
	var waypoints: Array[Vector3] = []
	for stop in stops:
		var tile := stop / _metres_per_voxel
		waypoints.append(Vector3(tile.x, height, tile.y))
	return waypoints


func order_entity() -> Entity:
	if entity_manager == null:
		return null
	if order_entity_id != 0:
		return entity_manager.get_entity(order_entity_id)
	return entity_manager.get_controlled_entity()


## The tile key covering a world position at this view's level.
func _key_at(world: Vector2) -> String:
	var tile := _tile_at(world)
	return MapSource.key_of(level, tile.x, tile.y)


func _tile_at(world: Vector2) -> Vector2i:
	return Vector2i((world / (_tile_pixels * _level_metres())).floor())


## The symbols and names of this level, worked out anew only when something they depend on has changed.
func _current_layout() -> MapLayout:
	var basis := [
		level, source.layers_version(level), _selected_place, _selected_service, hidden_kinds,
		marks.all() if marks != null else [], TranslationServer.get_locale(),
	]
	if _layout == null or basis != _layout_basis:
		_layout_basis = basis.duplicate()
		_areas = _measured_areas()
		_layout = _lay_out()
	return _layout


## Lays out this level, the most important first, since that is who gets the room: what the player chose, landmarks,
## towns by size, their services, sites, and in what is left the names written across the country.
func _lay_out() -> MapLayout:
	var layout := MapLayout.new(_level_metres())
	var font := get_theme_default_font()
	var chosen_id := _text_of(_selected_place, "id")

	var towns: Array = []
	var sites: Array = []
	for place: Dictionary in source.places_at(level):
		if not _text_of(place, "tier").is_empty():
			if draws_town_symbols():
				layout.keep_clear(_position_of(place), _box_round(_SYMBOL_RADII.get(_text_of(place, "tier"), 5.0)))
			if _text_of(place, "id") != chosen_id:
				towns.append(place)
		elif _text_of(place, "id") != chosen_id and not MapSites.is_hidden(_text_of(place, "kind"), hidden_kinds):
			sites.append(place)
	_lay_out_own_marks(layout, font)

	if not _selected_place.is_empty():
		_lay_out_place(layout, _selected_place, font, true)
	if not _selected_service.is_empty():
		var spot := layout.add_icon(
			MapLayout.Role.SERVICE, _selected_service, _position_of(_selected_service), SERVICE_ICON_PIXELS
		)
		var lines: Array[String] = [service_label(_selected_service)]
		if not service_hours(_selected_service).is_empty():
			lines.append(service_hours(_selected_service))
		var radius := SERVICE_ICON_PIXELS * 0.5 + _SERVICE_SELECTED_GAP
		layout.try_name(spot, lines, font, _LABEL_SIZE_DEFAULT, radius, true)

	var services: Array = []
	for service: Dictionary in source.services_at(level):
		var kind := _text_of(service, "kind")
		if kind in hidden_kinds or MapSource.service_identity(service) == MapSource.service_identity(_selected_service):
			continue
		if kind in LANDMARK_KINDS:
			layout.add_icon(MapLayout.Role.SERVICE, service, _position_of(service), SERVICE_ICON_PIXELS)
		elif draws_services():
			services.append(service)

	towns.sort_custom(_comes_first.bind(func(place: Dictionary) -> int: return TIERS.find(_text_of(place, "tier"))))
	for town: Dictionary in towns:
		_lay_out_place(layout, town, font)
	for members: Array[Dictionary] in MapLayout.grouped(services, _level_metres()):
		var box := _box_round(SERVICE_ICON_PIXELS * 0.5)
		if members.size() > 1:
			box = box.merge(_count_box(members.size()))
		layout.add_group(MapLayout.Role.SERVICE, members, box)
	sites.sort_custom(_comes_first.bind(func(place: Dictionary) -> int: return MapSites.rank_of(_text_of(place, "kind"))))
	for site: Dictionary in sites:
		_lay_out_place(layout, site, font)

	_lay_out_area_names(layout)
	if level >= MapSource.REGIONS_MIN_LEVEL:
		_lay_out_regions(layout)
	return layout


## By rank and then by id, so that the same places are always laid out in the same order.
static func _comes_first(a: Dictionary, b: Dictionary, rank_of: Callable) -> bool:
	var rank_a: int = rank_of.call(a)
	var rank_b: int = rank_of.call(b)
	return rank_a < rank_b if rank_a != rank_b else str(a.get("id")) < str(b.get("id"))


## The player's marks are drawn by [method _draw_marks] over everything; here they only get their room.
func _lay_out_own_marks(layout: MapLayout, font: Font) -> void:
	if marks == null:
		return
	var edge := _marker_pixels()
	for mark in marks.all():
		var width := font.get_string_size(str(mark["name"]), HORIZONTAL_ALIGNMENT_LEFT, -1, _LABEL_SIZE_DEFAULT).x
		var at := Vector2(float(mark["x"]), float(mark["y"]))
		var height := MapLayout.line_height_of(_LABEL_SIZE_DEFAULT)
		layout.keep_clear(at, Rect2(-_MARK_ANCHOR * edge, Vector2.ONE * edge))
		layout.keep_clear(at, Rect2(-width * 0.5, -edge * _MARK_ANCHOR.y - height, width, height))


## A town gets a name; a site its symbol, if that has room, and with it a name.
func _lay_out_place(layout: MapLayout, place: Dictionary, font: Font, always := false) -> void:
	var tier := _text_of(place, "tier")
	var text: Array[String] = [label_of(place)]
	if not tier.is_empty():
		var town := layout.add_nameless(MapLayout.Role.TOWN, place, _position_of(place))
		layout.try_name(
			town, text, font, _LABEL_SIZES.get(tier, _LABEL_SIZE_DEFAULT), _SYMBOL_RADII.get(tier, 5.0), always
		)
		return

	var site := layout.add_icon(MapLayout.Role.SITE, place, _position_of(place), MapSites.INK_PIXELS) if always \
			else layout.try_icon(MapLayout.Role.SITE, place, _position_of(place), MapSites.INK_PIXELS)
	if site != null and not text[0].is_empty() and (always or level <= _SITE_NAMES_MAX_LEVEL):
		layout.try_name(site, text, font, _LABEL_SIZE_DEFAULT, MapSites.INK_PIXELS * 0.5, always)


## The names of the marked areas, where they are wide enough for them: across the middle of a circle, and inside the
## border of any other shape.
func _lay_out_area_names(layout: MapLayout) -> void:
	var font := _spaced_font(_AREA_NAME_POINTS)
	var holes := _holes_by_owner()
	for area in _areas:
		var marker: Dictionary = area["marker"]
		if _text_of(marker, "label").is_empty():
			continue

		var named := area_label(marker)
		if marker.get("radius") != null:
			var box: Rect2 = area["box"]
			layout.try_lettering(
				MapLayout.Role.AREA, area, box.get_center(), named, font, _AREA_NAME_POINTS, box.size.x / _level_metres()
			)
			continue

		var outline := _corners_of(marker["points"])
		if not _is_hole(outline):
			var own_holes: Array[PackedVector2Array] = []
			own_holes.assign(holes.get(_owner_of(marker), []))
			layout.try_lettering_inside(MapLayout.Role.AREA, area, outline, own_holes, named, font, _AREA_NAME_POINTS)


## The enclaves in the provinces, by the province around them.
func _holes_by_owner() -> Dictionary[String, Array]:
	var holes: Dictionary[String, Array] = {}
	for area in _areas:
		if area["marker"].get("radius") == null:
			var outline := _corners_of(area["marker"]["points"])
			if _is_hole(outline):
				holes.get_or_add(_owner_of(area["marker"]), []).append(outline)
	return holes


## The server's outlines run with their province on the left, so the one round an enclave goes the other way round.
static func _is_hole(outline: PackedVector2Array) -> bool:
	return Geometry2D.is_polygon_clockwise(outline)


## The server numbers the outlines of one province [code]province:<index>-<outline>[/code].
func _owner_of(marker: Dictionary) -> String:
	return _text_of(marker, "id").get_slice("-", 0)


## The largest first, and smaller letters where the name does not fit at its proper size.
func _lay_out_regions(layout: MapLayout) -> void:
	var by_size := source.regions().duplicate()
	by_size.sort_custom(func(a: Dictionary, b: Dictionary) -> bool:
		var wider := float(a["spanMetres"]) - float(b["spanMetres"])
		return wider > 0.0 if wider != 0.0 else str(a["id"]) < str(b["id"])
	)
	for region: Dictionary in by_size:
		var across := float(region["spanMetres"]) / _level_metres()
		if across < _REGION_MIN_PIXELS:
			return
		var points := clampi(roundi(across * _REGION_POINTS_PER_PIXEL), _REGION_POINTS_MIN, _REGION_POINTS_MAX)
		while points >= _REGION_POINTS_MIN:
			var spot := layout.try_lettering(
				MapLayout.Role.REGION, region, _position_of(region), str(region["name"]).to_upper(), _spaced_font(points),
				points, across * _REGION_OVERRUN
			)
			if spot != null:
				break
			points -= 3


func _spaced_font(points: int) -> Font:
	if not _lettering.has(points):
		var spaced := FontVariation.new()
		spaced.base_font = get_theme_default_font()
		spaced.spacing_glyph = roundi(points * _LETTER_SPACING)
		_lettering[points] = spaced
	return _lettering[points]


static func _box_round(radius: float) -> Rect2:
	return Rect2(-Vector2.ONE * radius, Vector2.ONE * radius * 2.0)


## Draws what of the layout is in view and stands on drawn ground, the broad names under the rest.
func _draw_layout(layout: MapLayout) -> void:
	_spots_shown.clear()
	var view := Rect2(Vector2.ZERO, size)
	var hour := _hour_of_day()

	for spot in layout.spots:
		var at := _screen_of(spot)
		if spot.role in [MapLayout.Role.REGION, MapLayout.Role.AREA]:
			if view.intersects(Rect2(at + spot.name_box.position, spot.name_box.size)):
				_draw_name(spot, at)
		elif view.grow(SERVICE_ICON_PIXELS).has_point(at) and _ground_shown.has(_tile_at(_position_of(spot.entry))):
			_spots_shown.append(spot)

	for spot in _spots_shown:
		if spot.role == MapLayout.Role.SITE:
			var icon := MapSites.icon_of(_text_of(spot.entry, "kind"))
			draw_icon(self, icon, _screen_of(spot), MapSites.ICON_PIXELS, _ICON_CENTRE, Color(1.0, 1.0, 1.0, _arrived()))
		elif spot.role == MapLayout.Role.SERVICE:
			var is_any_open := spot.members.is_empty() and is_open(spot.entry, hour) \
					or spot.members.any(func(service: Dictionary) -> bool: return is_open(service, hour))
			draw_service_glyph(
				self, _screen_of(spot), _text_of(spot.entry, "kind"), SERVICE_ICON_PIXELS, is_any_open,
				spot.entry == _selected_service
			)
			if spot.members.size() > 1:
				_draw_count(_screen_of(spot), spot.members.size())
	for spot in _spots_shown:
		if spot.has_name():
			_draw_name(spot, _screen_of(spot))


## Where [param spot] is on screen. The layout is in the pixels of the level, which a zoom under way has yet to reach.
func _screen_of(spot: MapLayout.Spot) -> Vector2:
	return _to_screen(Vector2(spot.at.x, -spot.at.y) * _level_metres())


func _draw_name(spot: MapLayout.Spot, at: Vector2) -> void:
	var ink := _PLACE_INK
	var halo := _PLACE_HALO
	match spot.role:
		MapLayout.Role.REGION:
			ink = _REGION_WATER_INK if spot.entry.get("water", false) else _REGION_INK
			halo = _REGION_HALO
		MapLayout.Role.AREA:
			ink = Color((spot.entry["style"]["ink"] as Color).darkened(0.3), 0.9)
			halo = _REGION_HALO
		MapLayout.Role.SERVICE:
			ink = _LABEL_SELECTED
			halo = _LABEL_HALO
		_ when spot.entry == _selected_place:
			ink = _PLACE_SELECTED

	# The names of the new level come up while the old one's ground makes way.
	ink.a *= _arrived()
	halo.a *= _arrived()
	for i in spot.lines.size():
		var width := spot.font.get_string_size(spot.lines[i], HORIZONTAL_ALIGNMENT_LEFT, -1, spot.points).x
		var from := at + spot.name_box.position
		from.x += (spot.name_box.size.x - width) * 0.5
		from.y += spot.line_height * (i + 0.8)
		_draw_haloed(spot.font, from, spot.lines[i], spot.points, ink, halo)


## The badge with how many services an icon stands for, on its lower right corner, from the icon's middle.
func _count_box(count: int) -> Rect2:
	var width := get_theme_default_font().get_string_size(str(count), HORIZONTAL_ALIGNMENT_LEFT, -1, _COUNT_POINTS).x
	return Rect2(2.0, 1.0, width + 6.0, _COUNT_POINTS + 2.0)


func _draw_count(at: Vector2, count: int) -> void:
	var box := _count_box(count)
	box.position += at.round()
	get_theme_stylebox("panel", "CountBadge").draw(get_canvas_item(), box)
	draw_string(
		get_theme_default_font(), Vector2(box.position.x + 3.0, box.end.y - 2.5), str(count), HORIZONTAL_ALIGNMENT_LEFT, -1,
		_COUNT_POINTS, UiStyle.TEXT
	)


## Text with a halo behind it, the fog colour unless [param halo] says otherwise.
func _draw_haloed(font: Font, origin: Vector2, text: String, points: int, ink: Color, halo: Color = _LABEL_HALO) -> void:
	draw_string_outline(font, origin, text, HORIZONTAL_ALIGNMENT_LEFT, -1, points, _HALO_PIXELS, halo)
	draw_string(font, origin, text, HORIZONTAL_ALIGNMENT_LEFT, -1, points, ink)


## Draws one service glyph onto [param canvas], [param edge] pixels across and centred on [param at].
##
## Static and canvas-agnostic so the overlay's legend draws its swatches with exactly what the map draws:
## a key whose symbols were drawn by a second copy of this would sooner or later stop matching the map.
static func draw_service_glyph(
	canvas: CanvasItem, at: Vector2, kind: String, edge: float, open: bool = true, selected: bool = false
) -> void:
	var dim := Color(1.0, 1.0, 1.0, 1.0 if open else _SERVICE_CLOSED_ALPHA)

	if selected:
		canvas.draw_arc(at, edge * 0.5 + _SERVICE_SELECTED_GAP, 0.0, TAU, 24, _LABEL_SELECTED, 1.5, true)

	var icon: Texture2D = _SERVICE_ICONS.get(kind)
	if icon != null:
		draw_icon(canvas, icon, at, edge, _ICON_CENTRE, dim)
		return

	var radius := edge * _SERVICE_COIN_RADIUS
	canvas.draw_circle(at, radius + _SERVICE_RIM, _MARKER_OUTLINE * dim)
	canvas.draw_circle(at, radius, service_colour(kind) * dim)


## Draws [param icon] [param edge] pixels square, with its point [param anchor] - in fractions of its size - on
## [param at].
##
## The corner is snapped to a whole pixel. The icons are pixel art at twice the size they are drawn, so the
## linear filter averages each 2x2 block cleanly; half a pixel off, it smears every one of them.
static func draw_icon(
	canvas: CanvasItem, icon: Texture2D, at: Vector2, edge: float, anchor := _ICON_CENTRE, tint := Color.WHITE
) -> void:
	var extent := Vector2(edge, edge)
	canvas.draw_texture_rect(icon, Rect2((at - anchor * extent).round(), extent), false, tint)


## The ink a service kind is drawn in, so whatever else shows one - the compass - shows it in the same colour.
static func service_colour(kind: String) -> Color:
	return _SERVICE_COLOURS.get(kind, _LABEL_COLOUR)


## Whether [param service] is open at [param hour] of the in-game day.
##
## Always open when it keeps no hours - a ward stone does not shut - and when [param hour] is negative, which
## is how [method _hour_of_day] says the world clock has not been set: dimming every shop for want of a time
## would read as the whole map being shut. Hours that run past midnight wrap.
static func is_open(service: Dictionary, hour: float) -> bool:
	var from: Variant = service.get("openFrom")
	var to: Variant = service.get("openTo")
	if from == null or to == null or hour < 0.0 or float(from) == float(to):
		return true

	if float(from) < float(to):
		return hour >= float(from) and hour < float(to)

	return hour >= float(from) or hour < float(to)


## The hour of the in-game day from the world clock, or -1 while it has not been set.
func _hour_of_day() -> float:
	var clock: Node = ConnectionManager.world_clock
	if clock == null or not clock.IsAnchored():
		return -1.0

	var hour: float = clock.HourOfDay
	return hour


## What to print for a service: what it is, and in which settlement.
##
## The trade wins over the kind when there is one - "Bakery" says more than "Merchant" - and is printed through
## [method Object.tr] for the reason [method label_of] prints a landmark's kind that way: it arrives as an id,
## not as the server's English. A trade nobody has written a line for falls back to the kind.
func service_label(service: Dictionary) -> String:
	var what := ""

	var business := _text_of(service, "business")
	if _text_of(service, "kind") == "WORLD_EVENT" and not business.is_empty():
		# The event's id, named as the boards and Observation name it.
		what = tr("WORLD_EVENT_" + business.to_upper().replace("-", "_"))
		what = what.left(1).to_upper() + what.substr(1)
	elif not business.is_empty():
		var business_key := "BUSINESS_" + business.to_upper()
		var text := tr(business_key)
		if text != business_key:
			what = text

	if what.is_empty():
		var kind := _text_of(service, "kind")
		var kind_key := "SERVICE_" + kind
		what = tr(kind_key)
		if what == kind_key:
			what = kind.capitalize()

	var settlement := _text_of(service, "settlement")
	return what if settlement.is_empty() else "%s · %s" % [what, settlement]


## A service's opening hours as a line to print, or "" for one that keeps none.
func service_hours(service: Dictionary) -> String:
	var from: Variant = service.get("openFrom")
	var to: Variant = service.get("openTo")
	if from == null or to == null:
		return ""

	# A missing line comes back as the key, and the key has no placeholders - formatting it would be an error
	# rather than an ugly label. See the translation binaries next to general.csv.
	var format := tr("MAP_OPEN_HOURS")
	if format == "MAP_OPEN_HOURS":
		return ""

	return format % [int(from), int(to)]


## The player's own marks: a pin and a name, in their own ink.
##
## These do get a symbol of their own, unlike the world's places - nothing on the tile is drawn for them,
## because the server has never heard of them.
func _draw_marks() -> void:
	if marks == null:
		return

	var font := get_theme_default_font()
	var bounds := Rect2(Vector2.ZERO, size)
	var edge := _marker_pixels()

	for mark in marks.all():
		var at := _to_screen(Vector2(float(mark["x"]), float(mark["y"])))
		if not bounds.has_point(at):
			continue

		draw_icon(self, _MARK_ICON, at, edge, _MARK_ANCHOR)

		if font == null:
			continue

		var text := str(mark["name"])
		var width := font.get_string_size(text, HORIZONTAL_ALIGNMENT_LEFT, -1, _LABEL_SIZE_DEFAULT).x
		var origin := Vector2(at.x - width * 0.5, at.y - edge * _MARK_ANCHOR.y - 2.0)
		_draw_haloed(font, origin, text, _LABEL_SIZE_DEFAULT, _MARK_COLOUR)


## What to print for a place, or "" for one with nothing to say.
##
## A generated [code]name[/code] wins because it is the specific thing - "Elmford" beats "town". Failing that
## a kind is printed through [method Object.tr], which works precisely because [code]poi[/code] and
## [code]kind[/code] arrive as enum names rather than as the server's English labels: the landmark kinds are a
## closed set, so they can live in [code]general.csv[/code] like every other fixed string.
func label_of(place: Dictionary) -> String:
	var name_of := _text_of(place, "name")
	if not name_of.is_empty():
		return name_of

	var poi := _text_of(place, "poi")
	if not poi.is_empty():
		return tr("POI_" + poi)

	var kind := _text_of(place, "kind")
	if kind.is_empty():
		return ""

	# Untranslated keys come back as the key itself, which would print "FEATURE_LAVA_POOL" on the map. A kind
	# nobody has written a line for is better left unlabelled beside its symbol.
	var key := "FEATURE_" + kind
	var text := tr(key)
	return "" if text == key else text


## What a place is, as opposed to what it is called: a town, a shrine, a hot spring.
func kind_of(place: Dictionary) -> String:
	var key := "FEATURE_" + _text_of(place, "kind")
	if not _text_of(place, "tier").is_empty():
		key = "SETTLEMENT_TIER_" + _text_of(place, "tier")
	elif not _text_of(place, "poi").is_empty():
		key = "POI_" + _text_of(place, "poi")
	var text := tr(key)
	return _text_of(place, "kind").capitalize() if text == key else text


## One of a place's optional string fields, or "" when it has none.
##
## A place carries every field it could have and sends JSON null for the ones it has not - an unnamed
## landmark still arrives with a [code]name[/code] key. [method Dictionary.get]'s default only covers a
## key that is absent, and [method @GlobalScope.str] of null is the literal "<null>", so reading one
## straight puts that on the map in place of the fallback the caller meant to reach.
static func _text_of(place: Dictionary, key: String) -> String:
	var value: Variant = place.get(key)
	return "" if value == null else str(value)


## The symbol nearest [param at], or one whose name is under it when no symbol is near. Null over open ground.
func _spot_under(at: Vector2) -> MapLayout.Spot:
	var best: MapLayout.Spot = null
	var best_distance := _PLACE_HIT_RADIUS
	for spot in _spots_shown:
		var from := _screen_of(spot)
		var distance := from.distance_to(at)
		if spot.has_name() and Rect2(from + spot.name_box.position, spot.name_box.size).has_point(at):
			distance = minf(distance, _PLACE_HIT_RADIUS - 1.0)
		if distance < best_distance:
			best_distance = distance
			best = spot
	return best


func _draw_owned_entities() -> void:
	var bounds := Rect2(Vector2.ZERO, size)
	var edge := _marker_pixels()

	for dot in _owned_dots():
		var at := _to_screen(dot["at"])
		if bounds.has_point(at):
			draw_icon(self, _OWNED_ICON, at, edge)


## The master while a bestia is driven, and every other bestia, as [code]{slot, at}[/code] in world metres.
func _owned_dots() -> Array[Dictionary]:
	var dots: Array[Dictionary] = []
	if entity_manager == null:
		return dots

	var controlled_id: int = entity_manager.get_controlled_entity_id()
	var owned_ids: Array[int] = entity_manager.get_owned_entity_ids()

	for slot in owned_ids.size():
		var entity = entity_manager.get_entity(owned_ids[slot])
		if entity == null or owned_ids[slot] == controlled_id:
			continue
		dots.append({"slot": slot, "at": _metres_of(entity)})

	return dots


## Every journey of the player's own entities, in their slot colours: from where the entity stands along the
## way still ahead, with a pin at each stop and a larger one at the destination.
func _draw_journeys() -> void:
	if entity_manager == null:
		return

	var owned_ids: Array[int] = entity_manager.get_owned_entity_ids()
	var journeys: Dictionary = entity_manager.get_journeys()
	for entity_id in journeys:
		var slot := owned_ids.find(entity_id)
		if slot < 0:
			continue
		_draw_journey(journeys[entity_id], entity_manager.get_entity(entity_id), OwnedSlots.color_of(slot))


func _draw_journey(journey: JourneyComponentSMSG, entity: Entity, colour: Color) -> void:
	if not show_plain_walks and journey.Waypoints.size() <= 1 and journey.Name.is_empty():
		return

	var line := PackedVector2Array()
	if entity != null:
		line.append(_to_screen(_metres_of(entity)))
	for point in journey.Route:
		line.append(_to_screen(_metres_of_tile(point)))

	if line.size() >= 2:
		draw_polyline(line, _MARKER_OUTLINE, (_ROUTE_WIDTH + 2.0) * marker_scale, true)
		draw_polyline(line, colour, _ROUTE_WIDTH * marker_scale, true)

	var stops := journey.Waypoints
	for i in range(journey.NextIndex, stops.size()):
		var is_destination := i == stops.size() - 1
		_draw_stop(_to_screen(_metres_of_tile(stops[i])), i - journey.NextIndex + 1, colour, is_destination)


## The draft, dashed, from the entity it is for through every stop so far.
func _draw_draft() -> void:
	if draft.is_empty():
		return

	var entity := order_entity()
	var colour := _order_colour()
	var previous: Variant = null
	if entity != null:
		previous = _to_screen(_metres_of(entity))
	for i in draft.size():
		var at := _to_screen(draft[i])
		if previous != null:
			draw_dashed_line(previous, at, colour, _ROUTE_WIDTH * marker_scale, _DRAFT_DASH * marker_scale)
		_draw_stop(at, i + 1, colour, i == draft.size() - 1)
		previous = at


## A cross where a journey gave up, so the player can see where the bestia is stuck.
func _draw_failures() -> void:
	var edge := _marker_pixels()
	for entity_id in _failed_at:
		draw_icon(self, _FAILURE_ICON, _to_screen(_failed_at[entity_id]), edge)


## A stop's pin, or the destination's flag, over a spot in the entity's colour, and its number.
func _draw_stop(at: Vector2, number: int, colour: Color, is_destination: bool) -> void:
	var edge := _marker_pixels()
	var spot := edge * _STOP_SPOT_RATIO
	draw_circle(at, spot + marker_scale, _MARKER_OUTLINE)
	draw_circle(at, spot, colour)

	if is_destination:
		draw_icon(self, _DESTINATION_ICON, at, edge, _DESTINATION_ANCHOR)
	else:
		draw_icon(self, _STOP_ICON, at, edge, _STOP_ANCHOR)

	# Left of the pin's head rather than in it: the head is a few pixels across, and the flag waves right.
	var font := get_theme_default_font()
	var points := int(_STOP_FONT_SIZE * marker_scale * 0.5)
	var text := str(number)
	var width := font.get_string_size(text, HORIZONTAL_ALIGNMENT_LEFT, -1, points).x
	_draw_haloed(font, at + Vector2(-edge * 0.3 - width, -edge * 0.45), text, points, colour)


func _order_colour() -> Color:
	if entity_manager == null:
		return OwnedSlots.color_of(0)
	var id: int = order_entity_id if order_entity_id != 0 else entity_manager.get_controlled_entity_id()
	return OwnedSlots.color_of(maxi(entity_manager.get_owned_entity_ids().find(id), 0))


func _on_journey_changed(entity_id: int) -> void:
	if entity_manager.get_journey(entity_id) != null:
		_failed_at.erase(entity_id)
	queue_redraw()


func _on_journey_ended(message: JourneyEndedSMSG) -> void:
	if message.FailureName == "none":
		_failed_at.erase(message.EntityId)
	else:
		_failed_at[message.EntityId] = _metres_of_tile(message.Position)
	queue_redraw()


func _draw_dots(dots: Array[Vector2], icon: Texture2D) -> void:
	var bounds := Rect2(Vector2.ZERO, size)
	var edge := _marker_pixels()

	for world_at in dots:
		var at := _to_screen(world_at)
		if bounds.has_point(at):
			draw_icon(self, icon, at, edge)


func _on_detection_changed(_entity_id: int) -> void:
	queue_redraw()


## A master is a skull, a bestia a face: the player tells at a glance who is coming.
func _draw_detected() -> void:
	if entity_manager == null:
		return

	var bounds := Rect2(Vector2.ZERO, size)

	for detection in entity_manager.get_detections().values():
		for i in detection.Positions.size():
			var found: Vector3 = detection.Positions[i]
			_draw_detected_mark(_to_screen(Vector2(found.x, found.z) * _metres_per_voxel), detection.Masters[i], bounds)


func _draw_detected_mark(at: Vector2, master: bool, bounds: Rect2) -> void:
	if bounds.has_point(at):
		draw_icon(self, _DETECTED_MASTER_ICON if master else _DETECTED_CREATURE_ICON, at, _marker_pixels())


func _on_marked_prey_changed(_entity_id: int) -> void:
	queue_redraw()


## A Hunter's prey is a sight ring, so it is never taken for a creature Detect found.
func _draw_marked_prey() -> void:
	if entity_manager == null:
		return

	var bounds := Rect2(Vector2.ZERO, size)
	var edge := _marker_pixels()

	for prey in entity_manager.get_marked_prey().values():
		var at := _to_screen(Vector2(prey.Position.x, prey.Position.z) * _metres_per_voxel)
		if bounds.has_point(at):
			draw_icon(self, _PREY_ICON, at, edge)


## Every other guild member being played, in world metres, as its beacon last said: a few metres behind at
## most, and where the entity it plays is, master or bestia.
func _guild_dots() -> Array[Vector2]:
	var dots: Array[Vector2] = []
	if entity_manager == null:
		return dots

	var own_master_id: int = entity_manager.get_owned_master_entity_id()
	var beacons: Dictionary = entity_manager.get_guild_beacons()
	for entity_id in beacons:
		if entity_id == own_master_id:
			continue
		var beacon: GuildMemberBeaconComponentSMSG = beacons[entity_id]
		dots.append(Vector2(beacon.Position.x, beacon.Position.z) * _metres_per_voxel)

	return dots


## Every entity of the other party members, master or bestia, in world metres, as its beacon last said.
func _party_dots() -> Array[Vector2]:
	var dots: Array[Vector2] = []
	if entity_manager == null:
		return dots

	for beacon: PartyMemberBeaconComponentSMSG in entity_manager.get_party_beacons().values():
		dots.append(Vector2(beacon.Position.x, beacon.Position.z) * _metres_per_voxel)

	return dots


func _draw_player() -> void:
	var at: Variant = player_metres()
	if at == null:
		return

	var screen := _to_screen(at)
	if not Rect2(Vector2.ZERO, size).has_point(screen):
		return

	var edge := _marker_pixels()
	var forward := _player_forward()

	# No arrow until the character has turned at all. A default heading would point north on every spawn,
	# which reads as a heading rather than as the absence of one.
	if not forward.is_zero_approx():
		var arrow_at := screen + forward * edge * _ARROW_OFFSET
		_draw_arrow(arrow_at, forward, marker_scale, _MARKER_OUTLINE)
		_draw_arrow(arrow_at, forward, marker_scale * _ARROW_FILL_RATIO, _PLAYER_INK)

	draw_icon(self, _PLAYER_ICON, screen, edge)


## Edge of a marker icon at this view's [member marker_scale], in whole pixels.
func _marker_pixels() -> float:
	return roundf(_MARKER_ICON_PIXELS * marker_scale)


## An arrow head pointing along [param forward], scaled about [param at] rather than about its own centroid.
##
## Scaling about the point is what lets the light pass sit inside the dark one.
func _draw_arrow(at: Vector2, forward: Vector2, arrow_scale: float, colour: Color) -> void:
	var f := forward * arrow_scale
	var r := Vector2(-forward.y, forward.x) * arrow_scale

	draw_colored_polygon(PackedVector2Array([
		at + f * _ARROW_TIP,
		at - f * _ARROW_TAIL + r * _ARROW_HALF,
		at - f * _ARROW_NOTCH,
		at - f * _ARROW_TAIL - r * _ARROW_HALF,
	]), colour)


## Marks the top of the view as north.
##
## Static geometry, because this view is north-up and has no way not to be - see [method _to_screen], which is
## a translate and a flip with no rotation in it anywhere. If that ever stops being true, this is one of the
## two places that has to learn about it; the other is the player's arrow.
func _draw_north() -> void:
	if not show_north:
		return

	var centre_x := size.x * 0.5
	draw_icon(self, _NORTH_ICON, Vector2(centre_x, _NORTH_INSET), _NORTH_ICON_PIXELS, Vector2(0.5, 0.0))

	# draw_string positions the *baseline*, not the top left, so the ascent has to be added on and the width
	# measured to centre it. The project has no Theme resource, hence the default font.
	var font := get_theme_default_font()
	var width := font.get_string_size("N", HORIZONTAL_ALIGNMENT_LEFT, -1, _NORTH_FONT_SIZE).x
	var baseline := _NORTH_INSET + _NORTH_ICON_PIXELS + font.get_ascent(_NORTH_FONT_SIZE)

	_draw_haloed(font, Vector2(centre_x - width * 0.5, baseline), "N", _NORTH_FONT_SIZE, _NORTH_COLOUR)


## Which way the player faces in this view's pixels, or [constant Vector2.ZERO] when there is nothing to ask.
##
## The view's own y flip is the whole conversion. [method _to_screen] is a translate and a flip; applied to a
## direction rather than a point the translate drops out, so north (+z) becomes screen-up and east (+x) stays
## screen-right. The scale drops out too, which is why this needs no metres-per-pixel.
func _player_forward() -> Vector2:
	if entity_manager == null:
		return Vector2.ZERO

	var player = entity_manager.get_controlled_entity()
	if player == null:
		return Vector2.ZERO

	var facing: Vector3 = player.facing()

	return Vector2(facing.x, -facing.z)


func _gui_input(event: InputEvent) -> void:
	if not interactive:
		# A view that does not pan or zoom can still be pointed at. Reached through the gate rather than
		# folded into it because everything below is about panning, and the minimap does none of it.
		if event is InputEventMouseButton and event.button_index == MOUSE_BUTTON_LEFT and not event.pressed:
			pointed.emit(_to_world(event.position))
			accept_event()
		return

	if event is InputEventMouseButton:
		if event.button_index == MOUSE_BUTTON_LEFT:
			if event.pressed and event.double_click and not route_mode:
				_swallow_release = true
				_on_double_click(event.position)
			elif event.pressed:
				# In route mode a stop under the press is picked up and moved rather than the map.
				_dragging_stop = _stop_at(event.position) if route_mode else -1
				_dragging = _dragging_stop < 0
				_dragged = false
			elif _swallow_release:
				_swallow_release = false
			elif _dragging_stop >= 0:
				_dragging_stop = -1
			else:
				_dragging = false
				# A press and release without motion between them is a click, and a pan ends with a release
				# too - so without this the map would act on whatever was under the cursor at the end of
				# every drag, which is something on nearly every pan.
				if not _dragged:
					_on_click(event.position)
			accept_event()

		elif event.button_index == MOUSE_BUTTON_RIGHT:
			if event.pressed:
				_on_right_click(event.position)
			accept_event()

		# The camera's own zoom actions rather than the wheel buttons directly, so the map and the world behind
		# it can never disagree about which way the wheel means closer.
		#
		# Accepted whether or not the level moved, and that is the part that matters: Godot lets a wheel event a
		# [method Control._gui_input] did not accept carry on to [method Node._unhandled_input], where the spring
		# arm is listening - so without this the map zooms and the camera underneath it zooms with it.
		elif event.is_action_pressed("camera_zoom_in"):
			dismissed.emit()
			_zoom(-1, event.position)
			accept_event()
		elif event.is_action_pressed("camera_zoom_out"):
			dismissed.emit()
			_zoom(1, event.position)
			accept_event()

	elif event is InputEventMouseMotion and _dragging_stop >= 0:
		draft[_dragging_stop] = _to_world(event.position)
		draft_changed.emit()
		queue_redraw()
		accept_event()

	elif event is InputEventMouseMotion and _dragging:
		if not _dragged:
			dismissed.emit()
		_dragged = true
		_set_hover([], _hover_at)
		var mpp := _metres_per_pixel()
		centre.x -= event.relative.x * mpp
		centre.y += event.relative.y * mpp
		# A zoom under way goes on around the same ground, which is under the pointer still.
		_zoom_screen += event.relative
		follow_player = false
		_clamp_centre()
		queue_redraw()
		accept_event()

	elif event is InputEventMouseMotion:
		_update_hover(event.position)


func _notification(what: int) -> void:
	if what == NOTIFICATION_MOUSE_EXIT and not _hover_lines.is_empty():
		_set_hover([], _hover_at)
	elif what == NOTIFICATION_VISIBILITY_CHANGED and source != null and not is_visible_in_tree():
		source.stop_showing(self)


## Redraws only when what is under the pointer changed, or the card has to follow the pointer across it.
func _update_hover(at: Vector2) -> void:
	var lines := _hover_lines_at(at)
	if lines.is_empty() and _hover_lines.is_empty():
		return

	_set_hover(lines, at)


## Takes the hover card away, for when the pointer has moved onto something over the view.
func clear_hover() -> void:
	if not _hover_lines.is_empty():
		_set_hover([], _hover_at)


func _set_hover(lines: Array[String], at: Vector2) -> void:
	_hover_lines = lines
	_hover_at = at
	_hover_layer.queue_redraw()


## The hover card for whatever is nearest under [param at]: the player's own marks and entities first, since they
## sit on top of the world's places, then services and places.
func _hover_lines_at(at: Vector2) -> Array[String]:
	var lines: Array[String] = []
	var reach := _PLACE_HIT_RADIUS * _metres_per_pixel()
	var world := _to_world(at)

	if marks != null:
		var mark := marks.nearest(world, reach)
		if mark >= 0:
			var mark_entry: Dictionary = marks.all()[mark]
			lines.assign([str(mark_entry["name"]), tr("MAP_HOVER_MARK"), grid_ref_of(Vector2(float(mark_entry["x"]), float(mark_entry["y"])))])
			return lines

	for dot in _owned_dots():
		if _to_screen(dot["at"]).distance_to(at) < _PLACE_HIT_RADIUS:
			var entity = entity_manager.get_entity(entity_manager.get_owned_entity_ids()[dot["slot"]])
			var name_of: String = entity.get_display_name() if entity != null else ""
			lines.assign([tr("MAP_HOVER_BESTIA") if name_of.is_empty() else name_of, grid_ref_of(dot["at"])])
			return lines

	if entity_manager != null:
		var beacons: Dictionary = entity_manager.get_guild_beacons()
		for entity_id in beacons:
			var beacon: GuildMemberBeaconComponentSMSG = beacons[entity_id]
			var beacon_at := Vector2(beacon.Position.x, beacon.Position.z) * _metres_per_voxel
			if entity_id != entity_manager.get_owned_master_entity_id() and _to_screen(beacon_at).distance_to(at) < _PLACE_HIT_RADIUS:
				var member = entity_manager.get_entity(entity_id)
				var name_of: String = member.get_display_name() if member != null else ""
				lines.assign([tr("MAP_HOVER_GUILD") if name_of.is_empty() else name_of, beacon.AreaName, grid_ref_of(beacon_at)])
				return lines

	var hit := _spot_under(at)
	if hit == null:
		var area := area_label(_area_under(at))
		if not area.is_empty():
			lines.append(area)
		return lines

	var entry := hit.entry
	if hit.members.size() > 1:
		lines.assign([tr("MAP_HOVER_GROUP") % [service_label(entry), hit.members.size()]])
		var hour := _hour_of_day()
		var open := hit.members.filter(func(service: Dictionary) -> bool: return is_open(service, hour)).size()
		if hit.members.any(func(service: Dictionary) -> bool: return not service_hours(service).is_empty()):
			lines.append(tr("MAP_HOVER_GROUP_OPEN") % open)
		return lines

	if hit.role == MapLayout.Role.SERVICE:
		lines.append(service_label(entry))
		var hours := service_hours(entry)
		if not hours.is_empty():
			lines.append(hours)
			lines.append(tr("MAP_HOVER_OPEN") if is_open(entry, _hour_of_day()) else tr("MAP_HOVER_CLOSED"))
		return lines

	var what := kind_of(entry)
	var named := label_of(entry)
	lines.append(what if named.is_empty() else named)
	if not named.is_empty() and what != named:
		lines.append(what)
	lines.append(grid_ref_of(_position_of(entry)))
	if hit.role == MapLayout.Role.TOWN:
		var services := services_of_settlement(named)
		if not services.is_empty():
			lines.append(tr("MAP_HOVER_SERVICES") % services.size())
	return lines


## The card, beside the pointer and kept inside the view. Drawn on [member _hover_layer].
func _draw_hover() -> void:
	var font := get_theme_default_font()
	if _hover_lines.is_empty() or font == null:
		return

	var width := 0.0
	var height := 0.0
	for i in _hover_lines.size():
		var points := _HOVER_TITLE_SIZE if i == 0 else _HOVER_LINE_SIZE
		width = maxf(width, font.get_string_size(_hover_lines[i], HORIZONTAL_ALIGNMENT_LEFT, -1, points).x)
		height += font.get_height(points)

	var box := Rect2(_hover_at + _HOVER_OFFSET, Vector2(width, height) + Vector2.ONE * _HOVER_PADDING * 2.0)
	box.position.x = minf(box.position.x, size.x - box.size.x)
	box.position.y = minf(box.position.y, size.y - box.size.y)
	_hover_layer.draw_rect(box, _HOVER_FILL)
	_hover_layer.draw_rect(box, _HOVER_BORDER, false, 1.0)

	var baseline := box.position.y + _HOVER_PADDING
	for i in _hover_lines.size():
		var points := _HOVER_TITLE_SIZE if i == 0 else _HOVER_LINE_SIZE
		baseline += font.get_ascent(points)
		_hover_layer.draw_string(font, Vector2(box.position.x + _HOVER_PADDING, baseline), _hover_lines[i],
			HORIZONTAL_ALIGNMENT_LEFT, -1, points, _LABEL_SELECTED if i == 0 else _LABEL_COLOUR)
		baseline += font.get_descent(points)


## Moves the view a level closer or further out, keeping the world point under the cursor where it is.
##
## The view gets there over [constant _ZOOM_SECONDS], with the old level's tiles scaled under the new one's coming up.
## [method _to_screen] and [method _to_world] hold for what is drawn at every moment of it, so a click means what is
## under it and a pan can start at once.
func _zoom(steps: int, at: Vector2) -> void:
	var at_step := _levels.find(level)
	var next: int = _levels[clampi(at_step + steps, 0, _levels.size() - 1)]
	if at_step < 0 or next == level:
		return

	_zoom_world = _to_world(at)
	_zoom_screen = at
	_zoom_from_scale = log(_metres_per_pixel()) / log(2.0)
	_zoom_from_level = level
	_zoom_done = 0.0
	level = next
	follow_player = false
	queue_redraw()


## How far the zoom under way has come, eased out: 1 at rest.
func _arrived() -> float:
	return _zoom_done * (2.0 - _zoom_done)


func _level_metres() -> float:
	return pow(2.0, level)


## Metres per pixel as drawn now, between two levels while a zoom is under way.
func _metres_per_pixel() -> float:
	return _level_metres() if _zoom_done >= 1.0 else pow(2.0, lerpf(_zoom_from_scale, level, _arrived()))


## The centre that has [param world] under the pixel [param at] at [param mpp] metres per pixel.
func _centre_putting(world: Vector2, at: Vector2, mpp: float) -> Vector2:
	return world - (at - size * 0.5) * Vector2(mpp, -mpp)


func _put_under(world: Vector2, at: Vector2) -> void:
	centre = _centre_putting(world, at, _metres_per_pixel())
	_clamp_centre()


## Holds the view over the world.
##
## The world wraps but the map deliberately draws it once, so panning has to stop somewhere and the world's
## own edge is the only honest place. Without this the centre walks off into ground that has no tiles, and
## the panel becomes fog with nothing in it to say which way is back.
func _clamp_centre() -> void:
	if _world_width > 0.0:
		centre.x = clampf(centre.x, 0.0, _world_width)
	if _world_height > 0.0:
		centre.y = clampf(centre.y, 0.0, _world_height)


## [param world] metres in the viewport's coordinates, where a popup about that point opens.
func viewport_position_of(world: Vector2) -> Vector2:
	return get_global_transform_with_canvas() * _to_screen(world)


func _to_screen(world: Vector2) -> Vector2:
	var mpp := _metres_per_pixel()
	return Vector2(
		(world.x - centre.x) / mpp + size.x * 0.5,
		size.y * 0.5 - (world.y - centre.y) / mpp
	)


func _to_world(screen: Vector2) -> Vector2:
	var mpp := _metres_per_pixel()
	return Vector2(
		centre.x + (screen.x - size.x * 0.5) * mpp,
		centre.y + (size.y * 0.5 - screen.y) * mpp
	)


## The player's position in world metres, or null when there is no player entity yet.
##
## Godot is Y-up and the server is Z-up, so the map's northing is the entity's [code]z[/code] - the same
## swap [code]Vec3Convert[/code] performs in the other direction. Positions are in voxels, which is why
## the world's metres-per-voxel is read from [code]/meta[/code] rather than assumed to be one.
func player_metres() -> Variant:
	if entity_manager == null:
		return null

	var player = entity_manager.get_controlled_entity()
	if player == null:
		return null

	return _metres_of(player)


func _metres_of(entity: Node3D) -> Vector2:
	return Vector2(entity.global_position.x, entity.global_position.z) * _metres_per_voxel


## [param metres] east and north as a Godot position on the ground, the way a skill aimed there is sent.
func tile_of_metres(metres: Vector2) -> Vector3:
	return Vector3(metres.x, 0.0, metres.y) / _metres_per_voxel


## A server position in tiles, as the journey messages carry them, in world metres.
func _metres_of_tile(tile: Vector3) -> Vector2:
	return Vector2(tile.x, tile.z) * _metres_per_voxel
