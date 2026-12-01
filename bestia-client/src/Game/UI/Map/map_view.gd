class_name MapView
extends Control

## Draws a window onto the world map, out of tiles fetched by a [MapSource].
##
## Used twice: as the minimap, following the player at a fixed close zoom, and as the full overlay, panned
## and zoomed by hand. The difference is entirely in [member interactive] and [member follow_player] - the
## drawing is one thing, because a minimap is a map view that happens to be small.
##
## [b]Zoom is discrete.[/b] A level means a fixed metres-per-pixel, so a tile is always drawn at its native
## size and the map stays crisp. Zooming changes which level is fetched rather than scaling what is
## already here, which is what keeps hand-drawn line work from turning to mush.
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

## The player marker: a dark hull with a lighter one inside it, so it reads over any tile. The light one is the
## driven entity's slot colour from [OwnedSlots], as are the dots of the player's other entities.
const _MARKER_OUTLINE := Color(0.15, 0.11, 0.08)
## A treasure map's circle, in the gold the shimmer of Treasure Sense uses.
const _TREASURE_INK := Color(0.9, 0.68, 0.2)

## How each marker style the server sends is drawn, in drawing order: broad shapes first, so a war zone is never
## hidden under a province border. A war zone is blood red, so it is never read as a treasure map.
const _MARKER_STYLES := {
	"PROVINCE": {"ink": Color(0.35, 0.28, 0.22, 0.7), "fill": 0.0, "width": 1.0},
	"SETTLEMENT": {"ink": Color(0.45, 0.32, 0.20), "fill": 0.0, "width": 1.5},
	"STRONGHOLD_GROUNDS": {"ink": Color(0.85, 0.65, 0.20), "fill": 0.08, "width": 2.0},
	"PROTECTED_ZONE": {"ink": Color(0.30, 0.58, 0.88), "fill": 0.08, "width": 2.0},
	"WAR_ZONE": {"ink": Color(0.82, 0.16, 0.12), "fill": 0.15, "width": 2.0},
	"TREASURE": {"ink": _TREASURE_INK, "fill": 0.0, "width": 2.0},
}
const _MARKER_STYLE_DEFAULT := {"ink": Color(0.15, 0.11, 0.08), "fill": 0.0, "width": 1.5}

## The arrow head, in pixels from the player's own position at [member marker_scale] 1. The notch is what
## stops it reading as a plain triangle, which at this size is the difference between "facing" and "here".
const _ARROW_TIP := 6.0
const _ARROW_TAIL := 3.5
const _ARROW_HALF := 4.0
const _ARROW_NOTCH := 1.0

## How much of the dark hull the lighter one inside it covers. A ratio rather than a second set of lengths, so
## that resizing the marker keeps the outline an outline instead of swallowing it.
const _ARROW_FILL_RATIO := 0.62

## The dot the marker falls back to before the character has turned, in pixels at [member marker_scale] 1.
const _DOT_OUTLINE_RADIUS := 4.0
const _DOT_FILL_RADIUS := 2.5

## How much larger the player's own marker is drawn than [member marker_scale] alone makes it. At the plain
## scale it came out smaller than a route's stop pins and no bigger than an owned bestia's dot, so the one
## thing on the map that is the player read as the least of them.
const _PLAYER_MARKER_BOOST := 1.5

## The north mark. Warm rather than the marker's amber, so that the fixed thing and the moving thing are not
## the same colour at a glance.
const _NORTH_COLOUR := Color(1.0, 0.94, 0.78)
const _NORTH_FONT_SIZE := 11
const _NORTH_PIP_TIP := 2.0
const _NORTH_PIP_BASE := 9.0
const _NORTH_PIP_HALF := 4.0
const _NORTH_PIP_INSET := 1.5

## The tip is a point rather than an edge, so pulling it in by the plain inset would barely move it. This is
## the ratio that keeps the light triangle's apex clear of the dark one's.
const _NORTH_PIP_TIP_INSET_RATIO := 1.6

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
const _MARK_PIN_RADIUS := 2.6

## Routes are drawn in the entity's slot colour from [OwnedSlots], over a dark edge like the marker's.
const _ROUTE_WIDTH := 2.0
const _DRAFT_DASH := 6.0
const _STOP_RADIUS := 3.0
const _DESTINATION_RADIUS := 4.5
const _STOP_FONT_SIZE := 10
## Stops are numbered only where a pin is big enough to hold a digit: the overlay, not the minimap.
const _NUMBERED_FROM_SCALE := 1.5
const _FAILURE_COLOUR := Color(0.92, 0.26, 0.22)
const _FAILURE_ARM := 4.0

## Point size per settlement tier, and for everything that is not a settlement. A city's name carries further
## than a hamlet's for the same reason its symbol does.
const _LABEL_SIZES := {
	"CITY": 18,
	"TOWN": 16,
	"VILLAGE": 13,
	"HAMLET": 12,
}
const _LABEL_SIZE_DEFAULT := 12

## Pixels above the symbol the name sits, per tier, so a name clears the mark it belongs to.
##
## Mirrors the radii `PlaceInk` draws server-side - a city is a walled block under three towers and the widest
## mark on the map, and a flat offset that cleared it would leave a hamlet's name floating. Kept in step by
## hand rather than sent with the place: the numbers are a drawing decision on each side, and shipping them
## per tile would put the atlas's pen sizes on the wire for every town.
const _LABEL_OFFSETS := {
	"CITY": 20.0,
	"TOWN": 16.0,
	"VILLAGE": 13.5,
	"HAMLET": 10.0,
}

## For everything that is not a settlement: the site marks are all about the same size.
const _LABEL_OFFSET := 11.3

## How near a click has to land to count as hitting a place. Generous next to the symbols, which are a few
## pixels across: this is a click on a name, and the name is what the player is aiming at.
const _PLACE_HIT_RADIUS := 14.0

## The service kinds there is a glyph for, in the order the legend lists them. The server's
## [code]MapService[/code] enum names; one it adds later still draws, as a plain dot, until it is given a
## glyph here.
const SERVICE_KINDS: Array[String] = [
	"MERCHANT", "MARKET", "INN", "TEMPLE", "GUARD", "WARD_STONE", "TOWN", "POST_OFFICE", "BESTIA_CENTER", "EMPYRITE_SEED",
	"STRONGHOLD", "WORLD_EVENT",
]

## The service kinds drawn at every zoom, as the server lists them: places players travel to from afar.
const LANDMARK_KINDS: Array[String] = ["EMPYRITE_SEED", "STRONGHOLD", "WORLD_EVENT"]

## Ink per service kind. Each kind also has its own silhouette - see [constant _SERVICE_SHAPES] - so the
## colour is a second cue rather than the only one, and none of them is the cool blue that means "mine".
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
}

## Each kind's outline, as points around its centre at radius one, screen y down. A kind with no entry - the
## merchant among them - is a round coin.
##
## Drawn by this view rather than baked into the tile like a town's symbol is, because a service is live: a
## baked icon would outlive the building it marks, and could not be selected, filtered or shown as closed.
const _SERVICE_SHAPES := {
	# A market stall's diamond.
	"MARKET": [Vector2(0.0, -1.1), Vector2(1.1, 0.0), Vector2(0.0, 1.1), Vector2(-1.1, 0.0)],
	# A house: a roof on a box.
	"INN": [
		Vector2(0.0, -1.1), Vector2(1.0, -0.15), Vector2(1.0, 0.95), Vector2(-1.0, 0.95), Vector2(-1.0, -0.15),
	],
	# A spire.
	"TEMPLE": [Vector2(0.0, -1.25), Vector2(0.9, 0.95), Vector2(-0.9, 0.95)],
	# A shield.
	"GUARD": [
		Vector2(-0.95, -0.95), Vector2(0.95, -0.95), Vector2(0.95, 0.15), Vector2(0.0, 1.1), Vector2(-0.95, 0.15),
	],
	# A standing stone, narrower at the top.
	"WARD_STONE": [Vector2(-0.35, -1.2), Vector2(0.35, -1.2), Vector2(0.55, 1.0), Vector2(-0.55, 1.0)],
	# A sign on a post.
	"TOWN": [
		Vector2(-1.0, -1.1), Vector2(1.0, -1.1), Vector2(1.0, 0.0), Vector2(0.2, 0.0), Vector2(0.2, 1.1),
		Vector2(-0.2, 1.1), Vector2(-0.2, 0.0), Vector2(-1.0, 0.0),
	],
	# A letter.
	"POST_OFFICE": [Vector2(-1.1, -0.7), Vector2(1.1, -0.7), Vector2(1.1, 0.7), Vector2(-1.1, 0.7)],
	# A heart: where bestia are cared for.
	"BESTIA_CENTER": [
		Vector2(0.0, -0.55), Vector2(0.35, -1.0), Vector2(0.85, -1.0), Vector2(1.15, -0.55), Vector2(1.0, 0.05),
		Vector2(0.0, 1.1), Vector2(-1.0, 0.05), Vector2(-1.15, -0.55), Vector2(-0.85, -1.0), Vector2(-0.35, -1.0),
	],
	# A small sprout, as the seed stands in the world.
	"EMPYRITE_SEED": [Vector2(0.0, -1.0), Vector2(0.65, 0.8), Vector2(-0.65, 0.8)],
	# The Empyrite crystal's six sides.
	"STRONGHOLD": [
		Vector2(0.0, -1.3), Vector2(1.1, -0.65), Vector2(1.1, 0.65), Vector2(0.0, 1.3), Vector2(-1.1, 0.65),
		Vector2(-1.1, -0.65),
	],
	# A burst: something is happening here.
	"WORLD_EVENT": [
		Vector2(0.0, -1.3), Vector2(0.35, -0.35), Vector2(1.3, 0.0), Vector2(0.35, 0.35), Vector2(0.0, 1.3),
		Vector2(-0.35, 0.35), Vector2(-1.3, 0.0), Vector2(-0.35, -0.35),
	],
}

## Glyph size in pixels, and the dark rim drawn under it so it reads over any tile - the player marker's trick.
const _SERVICE_RADIUS := 4.5
const _SERVICE_RIM := 1.5

## The ring around the selected service, in the selected label's ink.
const _SERVICE_SELECTED_GAP := 2.5

## How much of a closed service's ink is left. Dimmed rather than hidden: a baker that is shut is still where
## the bakery is, and a player planning a trip wants to know that.
const _SERVICE_CLOSED_ALPHA := 0.4

## The finest-detail levels are the only ones the server lists services at. Asking at coarser levels would be
## a request per tile that exists only to be answered with nothing - and drawing them coarser than this, from
## the tiles underneath, piles a town's services into one heap of glyphs.
const _SERVICES_MAX_LEVEL := 3

## How far ahead of its due time a tile's services may be re-asked for.
##
## A tile is confirmed a moment after the redraw that asked for it, and the redraw that finds it stale again
## comes exactly one interval after that redraw - so without some slack it is a few milliseconds short of
## stale and waits a whole second interval, making every refresh twice as slow as it says.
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

## The player picked a place on the map. Carries the whole entry - see [method MapSource.places_of] - so a
## listener can put it on the compass without asking anything back.
signal place_selected(place: Dictionary)

## The player picked a service on the map, or the selected one went away - an empty [param service] says
## that. Carries the whole entry, as [method MapSource.services_of] returns it.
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

## The player clicked a view that does not pan - the minimap - at [param at] world metres.
signal pointed(at: Vector2)

## The drafted stops changed; see [member draft].
signal draft_changed

## Metres per pixel is 2^level, so 0 is one metre to the pixel and 7 - the coarsest the server serves - is 128.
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

## Size of the player marker, as a multiple of the size the minimap is tuned for.
##
## Exported for the same reason the zoom is: the minimap is a 168 pixel window, where a 6 pixel arrow is a
## fair share of the view, while on the full overlay that same arrow is a speck. Scales the dot the marker
## falls back to as well, so an unturned character does not change size relative to a turned one.
@export_range(0.25, 4.0, 0.05, "or_greater") var marker_scale: float = 1.0:
	set(value):
		marker_scale = value
		queue_redraw()

## How old a tile's services may get before this view asks again, in seconds.
##
## Per view because the answer is: the overlay is being read and wants a building that burned down a minute
## ago gone from it, the minimap is glanced at and can wait a couple. A re-ask is a conditional request, so
## an unchanged tile costs a 304.
@export var services_refresh_seconds: float = 120.0

## Service kinds the player has switched off in the legend. Filters both what is drawn and what a click can
## hit, so a hidden kind cannot be selected by clicking where it would have been.
var hidden_services: Array[String] = []:
	set(value):
		hidden_services = value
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

## The circles of the treasure maps in the bag: centre x, centre y and radius in metres. A cache lies somewhere
## inside each.
var treasure_circles: Array[Vector3] = []:
	set(value):
		treasure_circles = value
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

var _min_level: int = 0
var _max_level: int = 7
var _metres_per_voxel: float = 1.0

## Tile edge in pixels, from [code]/meta[/code]. Read rather than assumed: it sets both the metres a tile
## spans and the rectangle one is drawn into, so a server that changed it would otherwise misplace every tile
## rather than fail.
var _tile_pixels: int = 256

## World extent in metres, or zero before [code]/meta[/code] answers. Zero means "do not clamp" - an
## unclamped map is a worse map, but a map, and a wrong extent would be an empty one.
var _world_width: float = 0.0
var _world_height: float = 0.0

## Where the player was the last time this view redrew on their account, which way they faced, and where their
## other entities stood. Null until the first frame that sees them. Only [method _process] reads or writes them - see there for why a
## view that does not follow the player still has to watch them.
var _marker_at: Variant = null
var _marker_forward := Vector2.ZERO
var _owned_dots_drawn: Array[Dictionary] = []
var _guild_dots_drawn: Array[Vector2] = []

var _dragging := false

## The drafted stop being dragged in route mode, or -1.
var _dragging_stop := -1

## What the pointer rests on, as the lines of its hover card (the first is the title), and where the pointer is;
## no lines while it rests on nothing.
var _hover_lines: Array[String] = []
var _hover_at := Vector2.ZERO

## Whether the pointer moved between press and release. What separates a click from the end of a pan.
var _dragged := false

## The places drawn on the last frame, in the order they were collected. What [method _place_at] hit-tests
## against, so a click can only reach something the player can actually see.
var _visible_places: Array = []

## Feature id of the selected place, or 0. An id rather than the entry itself: the entries are rebuilt every
## frame from the source's cache, so holding one would keep highlighting a copy after the real one moved.
var _selected_id: int = 0

## The services drawn on the last frame, for [method _place_at] - the same reason [member _visible_places]
## exists. Hidden kinds are already left out.
var _visible_services: Array = []

## The selected service, or empty. The entry itself rather than only an id, unlike a place: it is what the
## label and the compass are written from, and it may be off screen or at a level that lists no services while
## it stays selected. Replaced by the fresh copy whenever its tile is answered again.
var _selected_service: Dictionary = {}
var _selected_service_identity: String = ""

## Tiles whose services were confirmed before this are re-asked for, however recently. Moved by
## [method revalidate_services].
var _services_since_msec: int = 0

## When this view last asked after its services, so [method _process] can wake a still map to ask again.
var _services_swept_msec: int = 0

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


func setup(map_source: MapSource, entities: Node) -> void:
	source = map_source
	entity_manager = entities

	source.tile_ready.connect(func(_key: String) -> void: queue_redraw())
	source.tile_absent.connect(func(_key: String) -> void: queue_redraw())
	source.places_ready.connect(func(_key: String, _places: Array) -> void: queue_redraw())
	source.habitat_ready.connect(func(_key: String) -> void: queue_redraw())
	source.habitat_species_changed.connect(func(_species_id: int) -> void: queue_redraw())
	source.services_ready.connect(_on_services_ready)
	source.meta_ready.connect(_on_meta_ready)
	entities.journey_changed.connect(_on_journey_changed)
	ConnectionManager.journey_ended.connect(_on_journey_ended)
	entities.detection_changed.connect(_on_detection_changed)
	entities.marked_prey_changed.connect(_on_marked_prey_changed)

	if not source.meta.is_empty():
		_on_meta_ready(source.meta)


func _on_meta_ready(meta: Dictionary) -> void:
	_min_level = int(meta.get("minLevel", 0))
	_max_level = int(meta.get("maxLevel", 7))
	_metres_per_voxel = float(meta.get("metresPerVoxel", 1.0))
	_tile_pixels = maxi(int(meta.get("tileSize", 256)), 1)
	_world_width = float(meta.get("worldWidthMetres", 0.0))
	_world_height = float(meta.get("worldHeightMetres", 0.0))
	level = clampi(level, _min_level, _max_level)
	_clamp_centre()
	queue_redraw()


## Jumps to a zoom level, clamped to the ladder this world actually has.
##
## What a caller opening a view should use rather than assigning [member level] itself: how many levels exist
## above the finest depends on the world's size, so a fixed number is a request and not a fact.
func go_to_level(to_level: int) -> void:
	level = clampi(to_level, _min_level, _max_level)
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
## player stands on at this level, so a caller can tell when they have walked into a new one and a repeat would
## ask for something new; null when there is no player or no meta yet, and nothing was asked.
func prefetch_around_player(extent_pixels: Vector2) -> Variant:
	var at: Variant = player_metres()
	if source == null or source.meta.is_empty() or at == null:
		return null

	var span := _tile_pixels * _metres_per_pixel()
	var last_x := _last_tile(_world_width, span)
	var last_y := _last_tile(_world_height, span)
	var home := Vector2i(floori(at.x / span), floori(at.y / span))
	var reach := extent_pixels * 0.5 * _metres_per_pixel()
	var margin := Vector2i(ceili(reach.x / span) + 1, ceili(reach.y / span) + 1)

	var wanted: Array[Vector2i] = []
	for ty in range(maxi(home.y - margin.y, 0), mini(home.y + margin.y, last_y) + 1):
		for tx in range(maxi(home.x - margin.x, 0), mini(home.x + margin.x, last_x) + 1):
			wanted.append(Vector2i(tx, ty))

	wanted.sort_custom(func(a: Vector2i, b: Vector2i) -> bool:
		return (a - home).length_squared() < (b - home).length_squared()
	)
	for tile in wanted:
		source.prefetch(level, tile.x, tile.y)

	return home


## Whether this view draws services at its current zoom. What the overlay shows its legend by, so the legend
## is only there when there is something on the map for it to switch.
func draws_services() -> bool:
	return level <= _SERVICES_MAX_LEVEL


## Centres on the player, if there is one to centre on.
func centre_on_player() -> void:
	var at: Variant = player_metres()
	if at != null:
		centre = at
		queue_redraw()


func _process(_delta: float) -> void:
	# In the tree, not merely this control's own flag: the minimap's panel hides itself when the player holds
	# no chart, and its view underneath stays `visible` - so following would redraw a widget nobody can see.
	if not is_visible_in_tree():
		return

	# The services under a map left open on a standing player go stale with nothing on screen moving, so the
	# refresh cannot wait for a redraw to happen for some other reason. A redraw is what asks.
	if Time.get_ticks_msec() - _services_swept_msec >= int(services_refresh_seconds * 1000.0):
		queue_redraw()

	if follow_player:
		centre_on_player()
		return

	# A view that has stopped following still has the player's marker in it, and the player under it keeps
	# walking. Nothing else here redraws on their account - tiles arrive once and then sit in the cache - so
	# without this the arrow stays where it was when the map opened while the ground under it is live.
	#
	# Compared rather than redrawn every frame: a map left open on a standing character, which is most of the
	# time one is open, then costs nothing.
	var at: Variant = player_metres()
	var forward := _player_forward()
	var owned_dots := _owned_dots()
	var guild_dots := _guild_dots()
	if at == _marker_at and forward == _marker_forward and owned_dots == _owned_dots_drawn and guild_dots == _guild_dots_drawn:
		return

	_marker_at = at
	_marker_forward = forward
	_owned_dots_drawn = owned_dots
	_guild_dots_drawn = guild_dots
	queue_redraw()


func _draw() -> void:
	# Before the early return, not after it: a view with nothing to draw yet still has to cover the world behind
	# it, or the map spends its first frames as a window onto the terrain.
	draw_rect(Rect2(Vector2.ZERO, size), _FOG)

	var now := Time.get_ticks_msec()
	_services_swept_msec = now

	if source == null or source.meta.is_empty():
		return

	var mpp := _metres_per_pixel()
	var span := _tile_pixels * mpp
	var half := size * 0.5

	var places: Array = []
	var services: Array = []
	# By id: a marker larger than a tile comes with every tile it touches.
	var markers := {}

	var lists_services := draws_services()
	var services_since := maxi(
		now - int(services_refresh_seconds * 1000.0) + _SERVICES_SLACK_MSEC, _services_since_msec
	)

	var west := centre.x - half.x * mpp
	var east := centre.x + half.x * mpp
	var south := centre.y - half.y * mpp
	var north := centre.y + half.y * mpp

	# Only the tiles the world actually has. The world wraps, and the server folds an out-of-world tile back
	# onto a real one - so without this the map draws the same ground once per world width, which at the
	# coarse levels fills the panel with copies of a chart a few pixels across.
	var last_x := _last_tile(_world_width, span)
	var last_y := _last_tile(_world_height, span)

	for ty in range(maxi(floori(south / span), 0), mini(floori(north / span), last_y) + 1):
		for tx in range(maxi(floori(west / span), 0), mini(floori(east / span), last_x) + 1):
			var key := MapSource.key_of(level, tx, ty)
			# Asked for on fogged ground too: a war zone shows wherever it is.
			source.want_markers(level, tx, ty)
			for marker in source.markers_of(key):
				markers[_text_of(marker, "id")] = marker

			var texture := source.cached(key)
			if texture == null:
				source.want(level, tx, ty)
				if not source.is_absent(key):
					_draw_enlarged(tx, ty, span)
				continue

			# The tile's north-west corner: world y grows north and screen y grows down, so the *top* edge
			# of a tile is its ty+1 boundary.
			var corner := _to_screen(Vector2(tx * span, (ty + 1) * span))
			draw_texture_rect(texture, Rect2(corner, Vector2(_tile_pixels, _tile_pixels)), false)
			_draw_habitat(key, corner, tx, ty)

			# Asked for only once the picture is here. A tile the player has charted none of answers 404
			# for both, so asking on the fog path would double the requests that exist to be refused.
			source.want_places(level, tx, ty)
			places.append_array(source.places_of(key))

			# Every zoom asks, for the landmarks; only close in are the shops drawn as well.
			source.want_services(level, tx, ty, services_since)
			for service in source.services_of(key):
				var kind := _text_of(service, "kind")
				if kind not in hidden_services and (lists_services or kind in LANDMARK_KINDS):
					services.append(service)

	_draw_border()
	_draw_gm_mana_layer()

	_visible_places = places
	_visible_services = services
	if show_grid:
		_draw_grid(west, east, south, north)
	_draw_places()
	_draw_services()
	_draw_marks()
	_draw_markers(markers.values())
	_draw_treasure_circles()
	_draw_journeys()
	_draw_draft()
	_draw_failures()
	_draw_guild_members()
	_draw_detected()
	_draw_marked_prey()
	_draw_owned_entities()
	_draw_player()
	_draw_pin()
	_draw_north()
	_draw_hover()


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


func _draw_treasure_circles() -> void:
	for circle in treasure_circles:
		var at := _to_screen(Vector2(circle.x, circle.y))
		# A map of rank three is exact; it still needs a mark a player can see.
		var radius := maxf(circle.z / _metres_per_pixel(), _PIN_RADIUS)
		for pass_ink: Color in [_MARKER_OUTLINE, _TREASURE_INK]:
			var width := 4.0 if pass_ink == _MARKER_OUTLINE else 2.0
			draw_arc(at, radius, 0.0, TAU, 48, pass_ink, width, true)


func _draw_markers(markers: Array) -> void:
	var order := _MARKER_STYLES.keys()
	markers.sort_custom(func(a: Dictionary, b: Dictionary) -> bool:
		return order.find(_text_of(a, "style")) < order.find(_text_of(b, "style"))
	)

	for marker in markers:
		var style: Dictionary = _MARKER_STYLES.get(_text_of(marker, "style"), _MARKER_STYLE_DEFAULT)
		if marker.get("radius") != null:
			_draw_marker_circle(marker, style)
		elif marker.get("points") is Array:
			_draw_marker_polygon(marker["points"], style)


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
	for i in range(0, flat.size() - 1, 2):
		outline.append(_to_screen(Vector2(float(flat[i]), float(flat[i + 1]))))
	if outline.size() < 3:
		return

	var ink: Color = style["ink"]
	if float(style["fill"]) > 0.0:
		draw_colored_polygon(outline, Color(ink, float(style["fill"])))
	outline.append(outline[0])
	draw_polyline(outline, ink, float(style["width"]), true)


func _draw_pin() -> void:
	if pin == null:
		return

	var at := _to_screen(pin)
	for pass_ink: Color in [_MARKER_OUTLINE, _LABEL_SELECTED]:
		var width := 4.0 if pass_ink == _MARKER_OUTLINE else 2.0
		draw_arc(at, _PIN_RADIUS, 0.0, TAU, 24, pass_ink, width, true)
		draw_line(at - Vector2(_PIN_RADIUS + 3.0, 0.0), at + Vector2(_PIN_RADIUS + 3.0, 0.0), pass_ink, width)
		draw_line(at - Vector2(0.0, _PIN_RADIUS + 3.0), at + Vector2(0.0, _PIN_RADIUS + 3.0), pass_ink, width)


## [param world] metres as a grid reference with a cell no finer than a pixel at this zoom. Empty before [code]/meta[/code] has said how big the world is.
func grid_ref_of(world: Vector2) -> String:
	if _world_width <= 0.0 or _world_height <= 0.0:
		return ""

	var digits := clampi(GridRef.MAX_DIGITS - ceili(log(_metres_per_pixel()) / log(10.0)), 1, GridRef.MAX_DIGITS)
	return GridRef.format(world.x, world.y, _world_width, _world_height, digits)


## The point under the mouse in world metres, or null while it is off this view.
func world_under_mouse() -> Variant:
	var at := get_local_mouse_position()
	if not Rect2(Vector2.ZERO, size).has_point(at):
		return null
	return _to_world(at)


## The services drawn on the last frame that stand in [param settlement].
func services_of_settlement(settlement: String) -> Array:
	return _visible_services.filter(func(service: Dictionary) -> bool: return _text_of(service, "settlement") == settlement)


## World width and height in metres, or zero before [code]/meta[/code].
func world_size() -> Vector2:
	return Vector2(_world_width, _world_height)


## Moves the view to [param world] metres and stops following the player.
func centre_on(world: Vector2) -> void:
	centre = world
	follow_player = false
	_clamp_centre()
	queue_redraw()


## The species the player is hunting, over the tile it lives on. Under the names and marks, which stay readable.
func _draw_habitat(key: String, corner: Vector2, tx: int, ty: int) -> void:
	if source.habitat_species == 0:
		return

	var overlay := source.habitat_of(key)
	if overlay == null:
		source.want_habitat(level, tx, ty)
		return

	draw_texture_rect(overlay, Rect2(corner, Vector2(_tile_pixels, _tile_pixels)), false)


## A left click that was not a pan: in route mode a stop, otherwise a question about what is there.
##
## A place or service clicked is selected too, which puts it on the compass. Fog answers nothing: the server
## refuses it as a destination anyway, and a card about ground nobody charted would have nothing to say.
func _on_click(at: Vector2) -> void:
	var hit := hit_at(at)
	if hit.is_empty():
		return

	if route_mode:
		add_stop(hit["world"])
		return

	if hit["kind"] == "place" or hit["kind"] == "service":
		_select({"entry": hit["entry"], "service": hit["kind"] == "service"})
	context_requested.emit(hit, at)


## A right click: go there at once - to the middle of whatever is under it - or with Shift, mark the ground. In
## route mode it takes away the stop under it instead.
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
		return
	if Input.is_key_pressed(KEY_SHIFT):
		mark_requested.emit(hit["world"])
		return
	travel_to(hit["world"])


## What is under [param at], nearest and most specific first, as
## [code]{kind, world, entry, index}[/code]: [code]kind[/code] is mark, bestia, place, service or ground;
## [code]world[/code] the point in world metres - the thing's own position, so a click near a town means the
## town; [code]entry[/code] the mark, place or service; [code]index[/code] the mark's, in [member marks].
## Empty over fog.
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

	var hit := _place_at(at)
	if not hit.is_empty():
		var entry: Dictionary = hit["entry"]
		return {"kind": "service" if hit["service"] else "place", "world": _position_of(entry), "entry": entry}

	return {"kind": "ground", "world": world}


## Index of the drafted stop under [param at], or -1.
func _stop_at(at: Vector2) -> int:
	for i in draft.size():
		if _to_screen(draft[i]).distance_to(at) < _PLACE_HIT_RADIUS:
			return i
	return -1


func _is_selected(hit: Dictionary) -> bool:
	var entry: Dictionary = hit["entry"]
	if hit["service"]:
		return MapSource.service_identity(entry) == _selected_service_identity

	return int(entry.get("id", 0)) == _selected_id


## Makes [param hit] - a [method _place_at] answer - the one selected thing on the map.
##
## One selection across places and services, because there is one second click: with a town and a shop both
## highlighted, which of them it travels to would be a guess.
func _select(hit: Dictionary) -> void:
	var entry: Dictionary = hit["entry"]

	if hit["service"]:
		_selected_id = 0
		_selected_service = entry
		_selected_service_identity = MapSource.service_identity(entry)
		service_selected.emit(entry)
	else:
		_selected_id = int(entry.get("id", 0))
		_deselect_service()
		place_selected.emit(entry)

	queue_redraw()


func _deselect_service() -> void:
	if _selected_service.is_empty():
		return

	_selected_service = {}
	_selected_service_identity = ""
	service_selected.emit({})
	queue_redraw()


## A tile's services were answered again: drop the selection if its service is no longer among them.
##
## Judged by where the service stands rather than by which key was asked: the minimap and the overlay list
## the same service under tiles of different levels, and whichever of them hears first that it is gone should
## be enough to let go of it.
func _on_services_ready(key: String, services: Array) -> void:
	if not _selected_service.is_empty() and _tile_holds(key, _position_of(_selected_service)):
		var fresh := {}
		for service in services:
			if MapSource.service_identity(service) == _selected_service_identity:
				fresh = service
				break

		if fresh.is_empty():
			_deselect_service()
		else:
			_selected_service = fresh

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

	ConnectionManager.send_on_journey(entity.entity_id, _waypoints_of(stops, entity))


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
	return null if entity == null else _metres_of(entity)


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
	var span := _tile_pixels * _metres_per_pixel()
	return MapSource.key_of(level, floori(world.x / span), floori(world.y / span))


## Names over the symbols the tiles already carry.
##
## [b]Labels only, never a symbol.[/b] The served tile is drawn with every mark already on it - see the
## server's `PlaceInk` - and is drawn without labels on purpose, because the client is the side with the font
## and the locale. Drawing a mark here as well would put two of them on every town.
func _draw_places() -> void:
	var font := get_theme_default_font()
	if font == null:
		return

	var bounds := Rect2(Vector2.ZERO, size)

	for place in _visible_places:
		var text := label_of(place)
		if text.is_empty():
			continue

		var at := _to_screen(Vector2(float(place.get("x", 0.0)), float(place.get("y", 0.0))))
		if not bounds.has_point(at):
			continue

		var tier := _text_of(place, "tier")
		var points: int = _LABEL_SIZES.get(tier, _LABEL_SIZE_DEFAULT)
		var lift: float = _LABEL_OFFSETS.get(tier, _LABEL_OFFSET)
		var width := font.get_string_size(text, HORIZONTAL_ALIGNMENT_LEFT, -1, points).x
		var origin := Vector2(at.x - width * 0.5, at.y - lift)

		var selected: bool = _selected_id != 0 and int(place.get("id", 0)) == _selected_id

		# A halo behind the text rather than a box, the same trick the atlas uses: a name over hatching or a
		# forest has to stay readable, and a plate behind every label would bury the map.
		_draw_haloed(font, origin, text, points, _PLACE_SELECTED if selected else _PLACE_INK, _PLACE_HALO)


## A glyph per service in view, dimmed where it is shut, and the selected one's name and hours over it.
func _draw_services() -> void:
	var bounds := Rect2(Vector2.ZERO, size).grow(_SERVICE_RADIUS)
	var hour := _hour_of_day()
	var selected_at: Variant = null

	for service in _visible_services:
		var at := _to_screen(_position_of(service))
		if not bounds.has_point(at):
			continue

		var selected := MapSource.service_identity(service) == _selected_service_identity
		draw_service_glyph(self, at, _text_of(service, "kind"), _SERVICE_RADIUS, is_open(service, hour), selected)
		if selected:
			selected_at = at

	if selected_at != null:
		_draw_service_label(selected_at, _selected_service)


## The selected service's name, and under it its hours, above its glyph.
##
## Only for the selected one. A town is a dozen services within a few pixels of each other, so a name on each
## would be a pile of text over the town's own; the glyph says what kind it is, and a click says the rest.
func _draw_service_label(at: Vector2, service: Dictionary) -> void:
	var font := get_theme_default_font()
	if font == null:
		return

	var lines: Array[String] = [service_label(service)]
	var hours := service_hours(service)
	if not hours.is_empty():
		lines.append(hours)

	var line_height := font.get_height(_LABEL_SIZE_DEFAULT)
	var baseline := at.y - _SERVICE_RADIUS - _SERVICE_RIM - _SERVICE_SELECTED_GAP - 3.0
	baseline -= line_height * (lines.size() - 1)

	for text in lines:
		var width := font.get_string_size(text, HORIZONTAL_ALIGNMENT_LEFT, -1, _LABEL_SIZE_DEFAULT).x
		_draw_haloed(font, Vector2(at.x - width * 0.5, baseline), text, _LABEL_SIZE_DEFAULT, _LABEL_SELECTED)
		baseline += line_height


## Text with a halo behind it, the fog colour unless [param halo] says otherwise.
func _draw_haloed(font: Font, origin: Vector2, text: String, points: int, ink: Color, halo: Color = _LABEL_HALO) -> void:
	draw_string_outline(font, origin, text, HORIZONTAL_ALIGNMENT_LEFT, -1, points, _HALO_PIXELS, halo)
	draw_string(font, origin, text, HORIZONTAL_ALIGNMENT_LEFT, -1, points, ink)


## Draws one service glyph onto [param canvas], centred on [param at].
##
## Static and canvas-agnostic so the overlay's legend draws its swatches with exactly what the map draws:
## a key whose symbols were drawn by a second copy of this would sooner or later stop matching the map.
static func draw_service_glyph(
	canvas: CanvasItem, at: Vector2, kind: String, radius: float, open: bool = true, selected: bool = false
) -> void:
	var fill := service_colour(kind)
	var rim := _MARKER_OUTLINE
	if not open:
		fill.a = _SERVICE_CLOSED_ALPHA
		rim.a = _SERVICE_CLOSED_ALPHA

	if selected:
		canvas.draw_arc(
			at, radius + _SERVICE_RIM + _SERVICE_SELECTED_GAP, 0.0, TAU, 24, _LABEL_SELECTED, 1.5, true
		)

	var shape: Array = _SERVICE_SHAPES.get(kind, [])
	if shape.is_empty():
		canvas.draw_circle(at, radius + _SERVICE_RIM, rim)
		canvas.draw_circle(at, radius, fill)
		return

	# Scaled about the centre rather than inset, like the player arrow: these are all convex enough that the
	# larger copy is a rim of near enough even width.
	canvas.draw_colored_polygon(_shape_at(shape, at, radius + _SERVICE_RIM), rim)
	canvas.draw_colored_polygon(_shape_at(shape, at, radius), fill)


## The ink a service kind is drawn in, so whatever else shows one - the compass - shows it in the same colour.
static func service_colour(kind: String) -> Color:
	return _SERVICE_COLOURS.get(kind, _LABEL_COLOUR)


static func _shape_at(shape: Array, at: Vector2, radius: float) -> PackedVector2Array:
	var points := PackedVector2Array()
	for point: Vector2 in shape:
		points.append(at + point * radius)
	return points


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

	for mark in marks.all():
		var at := _to_screen(Vector2(float(mark["x"]), float(mark["y"])))
		if not bounds.has_point(at):
			continue

		draw_circle(at, _MARK_PIN_RADIUS + 1.0, _MARKER_OUTLINE)
		draw_circle(at, _MARK_PIN_RADIUS, _MARK_COLOUR)

		if font == null:
			continue

		var text := str(mark["name"])
		var width := font.get_string_size(text, HORIZONTAL_ALIGNMENT_LEFT, -1, _LABEL_SIZE_DEFAULT).x
		var origin := Vector2(at.x - width * 0.5, at.y - _LABEL_OFFSET)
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
	# nobody has written a line for is better left unlabelled: its symbol is already drawn.
	var key := "FEATURE_" + kind
	var text := tr(key)
	return "" if text == key else text


## One of a place's optional string fields, or "" when it has none.
##
## A place carries every field it could have and sends JSON null for the ones it has not - an unnamed
## landmark still arrives with a [code]name[/code] key. [method Dictionary.get]'s default only covers a
## key that is absent, and [method @GlobalScope.str] of null is the literal "<null>", so reading one
## straight puts that on the map in place of the fallback the caller meant to reach.
static func _text_of(place: Dictionary, key: String) -> String:
	var value: Variant = place.get(key)
	return "" if value == null else str(value)


## The place or service under [param at], as [code]{"entry": Dictionary, "service": bool}[/code], or an
## empty [Dictionary]. Nearest wins, across both, so overlapping labels are reachable and a shop beside a
## town's name is as easy to hit as the name.
func _place_at(at: Vector2) -> Dictionary:
	var best := {}
	var best_distance := _PLACE_HIT_RADIUS

	for place in _visible_places:
		if label_of(place).is_empty():
			continue

		var distance := _to_screen(_position_of(place)).distance_to(at)
		if distance < best_distance:
			best_distance = distance
			best = {"entry": place, "service": false}

	for service in _visible_services:
		var distance := _to_screen(_position_of(service)).distance_to(at)
		if distance < best_distance:
			best_distance = distance
			best = {"entry": service, "service": true}

	return best


func _draw_owned_entities() -> void:
	var bounds := Rect2(Vector2.ZERO, size)

	for dot in _owned_dots():
		var at := _to_screen(dot["at"])
		if not bounds.has_point(at):
			continue

		draw_circle(at, _DOT_OUTLINE_RADIUS * marker_scale, _MARKER_OUTLINE)
		draw_circle(at, _DOT_FILL_RADIUS * marker_scale, OwnedSlots.color_of(dot["slot"]))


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
	var previous: Variant = _to_screen(_metres_of(entity)) if entity != null else null
	for i in draft.size():
		var at := _to_screen(draft[i])
		if previous != null:
			draw_dashed_line(previous, at, colour, _ROUTE_WIDTH * marker_scale, _DRAFT_DASH * marker_scale)
		_draw_stop(at, i + 1, colour, i == draft.size() - 1)
		previous = at


## A cross where a journey gave up, so the player can see where the bestia is stuck.
func _draw_failures() -> void:
	var arm := _FAILURE_ARM * marker_scale
	for entity_id in _failed_at:
		var at := _to_screen(_failed_at[entity_id])
		draw_line(at - Vector2(arm, arm), at + Vector2(arm, arm), _MARKER_OUTLINE, 4.0 * marker_scale)
		draw_line(at - Vector2(arm, -arm), at + Vector2(arm, -arm), _MARKER_OUTLINE, 4.0 * marker_scale)
		draw_line(at - Vector2(arm, arm), at + Vector2(arm, arm), _FAILURE_COLOUR, 2.0 * marker_scale)
		draw_line(at - Vector2(arm, -arm), at + Vector2(arm, -arm), _FAILURE_COLOUR, 2.0 * marker_scale)


## A stop's pin, numbered on a map big enough to read it. The destination is a size up.
func _draw_stop(at: Vector2, number: int, colour: Color, is_destination: bool) -> void:
	var radius := (_DESTINATION_RADIUS if is_destination else _STOP_RADIUS) * marker_scale
	draw_circle(at, radius + marker_scale, _MARKER_OUTLINE)
	draw_circle(at, radius, colour)

	if marker_scale < _NUMBERED_FROM_SCALE:
		return

	var font := get_theme_default_font()
	var text := str(number)
	var points := int(_STOP_FONT_SIZE * marker_scale * 0.5)
	var width := font.get_string_size(text, HORIZONTAL_ALIGNMENT_CENTER, -1, points).x
	var baseline := at + Vector2(-width * 0.5, points * 0.35)
	draw_string(font, baseline, text, HORIZONTAL_ALIGNMENT_CENTER, -1, points, _MARKER_OUTLINE)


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


## Under the player's own dots, which matter more when they overlap.
func _draw_guild_members() -> void:
	var bounds := Rect2(Vector2.ZERO, size)

	for world_at in _guild_dots():
		var at := _to_screen(world_at)
		if not bounds.has_point(at):
			continue

		draw_circle(at, _DOT_OUTLINE_RADIUS * marker_scale, _MARKER_OUTLINE)
		draw_circle(at, _DOT_FILL_RADIUS * marker_scale, UiStyle.GUILD)


func _on_detection_changed(_entity_id: int) -> void:
	queue_redraw()


## A master is a ring, a bestia a dot: the player tells at a glance who is coming.
func _draw_detected() -> void:
	if entity_manager == null:
		return

	var bounds := Rect2(Vector2.ZERO, size)

	for detection in entity_manager.get_detections().values():
		for i in detection.Positions.size():
			var found: Vector3 = detection.Positions[i]
			_draw_detected_mark(_to_screen(Vector2(found.x, found.z) * _metres_per_voxel), detection.Masters[i], bounds)


func _draw_detected_mark(at: Vector2, master: bool, bounds: Rect2) -> void:
	if not bounds.has_point(at):
		return

	draw_circle(at, _DOT_OUTLINE_RADIUS * marker_scale, _MARKER_OUTLINE)
	if master:
		draw_arc(at, _DOT_FILL_RADIUS * marker_scale, 0.0, TAU, 12, UiStyle.DANGER, 1.5 * marker_scale)
	else:
		draw_circle(at, _DOT_FILL_RADIUS * marker_scale, UiStyle.DANGER)


func _on_marked_prey_changed(_entity_id: int) -> void:
	queue_redraw()


## A Hunter's prey is a sight ring, so it is never taken for a creature Detect found.
func _draw_marked_prey() -> void:
	if entity_manager == null:
		return

	var bounds := Rect2(Vector2.ZERO, size)
	var ring := _DOT_FILL_RADIUS * 1.8 * marker_scale

	for prey in entity_manager.get_marked_prey().values():
		var at := _to_screen(Vector2(prey.Position.x, prey.Position.z) * _metres_per_voxel)
		if not bounds.has_point(at):
			continue

		draw_arc(at, ring, 0.0, TAU, 20, _MARKER_OUTLINE, 3.0 * marker_scale)
		draw_arc(at, ring, 0.0, TAU, 20, UiStyle.DANGER, 1.5 * marker_scale)
		for direction in [Vector2.UP, Vector2.DOWN, Vector2.LEFT, Vector2.RIGHT]:
			draw_line(at + direction * ring * 0.5, at + direction * ring * 1.4, UiStyle.DANGER, 1.5 * marker_scale)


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


func _draw_player() -> void:
	var at: Variant = player_metres()
	if at == null:
		return

	var screen := _to_screen(at)
	if not Rect2(Vector2.ZERO, size).has_point(screen):
		return

	var fill := _controlled_slot_color()
	var forward := _player_forward()
	var player_scale := marker_scale * _PLAYER_MARKER_BOOST

	# A dot until the character has turned at all. An arrow needs a direction to be honest about, and a
	# default one would point north on every spawn - which reads as a heading rather than as the absence of
	# one.
	if forward.is_zero_approx():
		draw_circle(screen, _DOT_OUTLINE_RADIUS * player_scale, _MARKER_OUTLINE)
		draw_circle(screen, _DOT_FILL_RADIUS * player_scale, fill)
		return

	# Dark under light, the same two passes the dot used: a chart tile can be any brightness, and a
	# single-colour marker disappears into half of them.
	_draw_arrow(screen, forward, player_scale, _MARKER_OUTLINE)
	_draw_arrow(screen, forward, player_scale * _ARROW_FILL_RATIO, fill)


func _controlled_slot_color() -> Color:
	var slot: int = entity_manager.get_owned_entity_ids().find(entity_manager.get_controlled_entity_id())
	return OwnedSlots.color_of(maxi(slot, 0))


## An arrow head pointing along [param forward], scaled about [param at] rather than about its own centroid.
##
## Scaling about the point is what lets the light pass sit inside the dark one while both stay centred on the
## player's actual position - the same trick the two concentric circles above play.
func _draw_arrow(at: Vector2, forward: Vector2, scale: float, colour: Color) -> void:
	var f := forward * scale
	var r := Vector2(-forward.y, forward.x) * scale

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
## two places that has to learn about it; the other is the player arrow.
func _draw_north() -> void:
	if not show_north:
		return

	var centre_x := size.x * 0.5

	# Two passes, dark under light, for the reason the player marker has two: the tile underneath can be any
	# brightness.
	_draw_north_pip(centre_x, 0.0, _MARKER_OUTLINE)
	_draw_north_pip(centre_x, _NORTH_PIP_INSET, _NORTH_COLOUR)

	# draw_string positions the *baseline*, not the top left, so the ascent has to be added on and the width
	# measured to centre it. The project has no Theme resource, hence the default font.
	var font := get_theme_default_font()
	var width := font.get_string_size("N", HORIZONTAL_ALIGNMENT_LEFT, -1, _NORTH_FONT_SIZE).x
	var baseline := _NORTH_PIP_BASE + 1.0 + font.get_ascent(_NORTH_FONT_SIZE)

	draw_string(font, Vector2(centre_x - width * 0.5, baseline), "N",
		HORIZONTAL_ALIGNMENT_LEFT, -1, _NORTH_FONT_SIZE, _NORTH_COLOUR)


## The pip, pulled [param inset] pixels in from every edge.
##
## Inset rather than scaled, unlike the player arrow above. The arrow is scaled about the player's own
## position, which is inside it; this triangle has no such point to scale about, and scaling it about its tip
## left the two passes sharing that vertex - so the light one had no dark edge exactly where it needed one.
func _draw_north_pip(centre_x: float, inset: float, colour: Color) -> void:
	draw_colored_polygon(PackedVector2Array([
		Vector2(centre_x, _NORTH_PIP_TIP + inset * _NORTH_PIP_TIP_INSET_RATIO),
		Vector2(centre_x - _NORTH_PIP_HALF + inset, _NORTH_PIP_BASE - inset),
		Vector2(centre_x + _NORTH_PIP_HALF - inset, _NORTH_PIP_BASE - inset),
	]), colour)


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
			if event.pressed:
				# In route mode a stop under the press is picked up and moved rather than the map.
				_dragging_stop = _stop_at(event.position) if route_mode else -1
				_dragging = _dragging_stop < 0
				_dragged = false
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
			_zoom(-1, event.position)
			accept_event()
		elif event.is_action_pressed("camera_zoom_out"):
			_zoom(1, event.position)
			accept_event()

	elif event is InputEventMouseMotion and _dragging_stop >= 0:
		draft[_dragging_stop] = _to_world(event.position)
		draft_changed.emit()
		queue_redraw()
		accept_event()

	elif event is InputEventMouseMotion and _dragging:
		_dragged = true
		_hover_lines.clear()
		var mpp := _metres_per_pixel()
		centre.x -= event.relative.x * mpp
		centre.y += event.relative.y * mpp
		follow_player = false
		_clamp_centre()
		queue_redraw()
		accept_event()

	elif event is InputEventMouseMotion:
		_update_hover(event.position)


func _notification(what: int) -> void:
	if what == NOTIFICATION_MOUSE_EXIT and not _hover_lines.is_empty():
		_hover_lines.clear()
		queue_redraw()


## Redraws only when what is under the pointer changed, or the card has to follow the pointer across it.
func _update_hover(at: Vector2) -> void:
	var lines := _hover_lines_at(at)
	if lines.is_empty() and _hover_lines.is_empty():
		return

	_hover_lines = lines
	_hover_at = at
	queue_redraw()


## The hover card for whatever is nearest under [param at]: the player's own marks and entities first, since they
## sit on top of the world's places, then services and places.
func _hover_lines_at(at: Vector2) -> Array[String]:
	var lines: Array[String] = []
	var reach := _PLACE_HIT_RADIUS * _metres_per_pixel()
	var world := _to_world(at)

	if marks != null:
		var mark := marks.nearest(world, reach)
		if mark >= 0:
			var entry: Dictionary = marks.all()[mark]
			lines.assign([str(entry["name"]), tr("MAP_HOVER_MARK"), grid_ref_of(Vector2(float(entry["x"]), float(entry["y"])))])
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

	var hit := _place_at(at)
	if hit.is_empty():
		return lines

	var entry: Dictionary = hit["entry"]
	if hit["service"]:
		lines.append(service_label(entry))
		var hours := service_hours(entry)
		if not hours.is_empty():
			lines.append(hours)
			lines.append(tr("MAP_HOVER_OPEN") if is_open(entry, _hour_of_day()) else tr("MAP_HOVER_CLOSED"))
		return lines

	lines.append(label_of(entry))
	var tier := _text_of(entry, "tier")
	if not tier.is_empty():
		lines.append(tr("SETTLEMENT_TIER_" + tier))
	lines.append(grid_ref_of(_position_of(entry)))
	var services := _visible_services.filter(func(s: Dictionary) -> bool: return _text_of(s, "settlement") == label_of(entry))
	if not services.is_empty():
		lines.append(tr("MAP_HOVER_SERVICES") % services.size())
	return lines


## The card, beside the pointer and kept inside the view.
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
	draw_rect(box, _HOVER_FILL)
	draw_rect(box, _HOVER_BORDER, false, 1.0)

	var baseline := box.position.y + _HOVER_PADDING
	for i in _hover_lines.size():
		var points := _HOVER_TITLE_SIZE if i == 0 else _HOVER_LINE_SIZE
		baseline += font.get_ascent(points)
		draw_string(font, Vector2(box.position.x + _HOVER_PADDING, baseline), _hover_lines[i],
			HORIZONTAL_ALIGNMENT_LEFT, -1, points, _LABEL_SELECTED if i == 0 else _LABEL_COLOUR)
		baseline += font.get_descent(points)


## Zooms a step, keeping the world point under the cursor where it is - so zooming follows what the player
## was looking at rather than drifting towards the middle.
func _zoom(steps: int, at: Vector2) -> void:
	var next := clampi(level + steps, _min_level, _max_level)
	if next == level:
		return

	var anchor := _to_world(at)
	level = next
	follow_player = false

	var mpp := _metres_per_pixel()
	centre.x = anchor.x - (at.x - size.x * 0.5) * mpp
	centre.y = anchor.y + (at.y - size.y * 0.5) * mpp
	_clamp_centre()
	queue_redraw()


func _metres_per_pixel() -> float:
	return pow(2.0, level)


## Fills the tile at [param tx], [param ty], which is not here, with its part of the nearest coarser one that is.
##
## Blurred, but the ground where it belongs rather than fog: what a zoom past the levels the source keeps whole
## shows while the finer tile is on its way - and for good while the api-server is down.
func _draw_enlarged(tx: int, ty: int, span: float) -> void:
	for up in range(1, _max_level - level + 1):
		var texture := source.cached(MapSource.key_of(level + up, tx >> up, ty >> up))
		if texture == null:
			continue

		# Which of the ancestor's (2^up)² parts this tile is. Image rows run north to south and world y runs
		# south to north, so the row is counted down from the ancestor's northern edge.
		var within := (1 << up) - 1
		var part := float(_tile_pixels) / float(1 << up)
		var region := Rect2((tx & within) * part, (within - (ty & within)) * part, part, part)

		var corner := _to_screen(Vector2(tx * span, (ty + 1) * span))
		draw_texture_rect_region(texture, Rect2(corner, Vector2(_tile_pixels, _tile_pixels)), region)
		return


## Index of the last tile the world has along an axis, or a bound past any screen when the extent is unknown.
func _last_tile(metres: float, span: float) -> int:
	if metres <= 0.0:
		return 1 << 30

	return maxi(ceili(metres / span), 1) - 1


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
