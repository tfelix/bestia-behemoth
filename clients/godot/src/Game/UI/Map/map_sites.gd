class_name MapSites

## The sites - every place that is no settlement - as the map draws, ranks and switches them.

## Edge of a site's icon on screen, in pixels.
const ICON_PIXELS := 20.0

## What the symbol fills of its icon, which has a wide margin.
const INK_PIXELS := 14.0

## The legend's switches, by the key that stands for a whole group in the notebook's list of hidden kinds, and the kinds
## in each; the first gives the switch its icon. The web client reads and writes the same keys, see its `sites.ts`.
## Where two sites collide, the one further up here is drawn.
const GROUPS: Dictionary[String, Array] = {
	"SITES_BUILT": ["FORT", "MONASTERY", "LIGHTHOUSE", "ROADSIDE_INN", "MINE", "MONUMENT"],
	"SITES_SACRED": ["SANCTUARY", "SHRINE", "SEAL", "POI"],
	"SITES_REMAINS": ["RUIN", "ASH_RUIN", "BATTLEFIELD", "TOMB"],
	"SITES_NATURE": ["WOUND", "LAVA_POOL", "VOLCANIC_VENT"],
}

const _ICONS: Dictionary[String, Texture2D] = {
	"FORT": preload("res://Game/UI/Map/Icons/site_fort.png"),
	"MONASTERY": preload("res://Game/UI/Map/Icons/site_monastery.png"),
	"LIGHTHOUSE": preload("res://Game/UI/Map/Icons/site_lighthouse.png"),
	"ROADSIDE_INN": preload("res://Game/UI/Map/Icons/site_roadside_inn.png"),
	"MINE": preload("res://Game/UI/Map/Icons/site_mine.png"),
	"MONUMENT": preload("res://Game/UI/Map/Icons/site_monument.png"),
	"SANCTUARY": preload("res://Game/UI/Map/Icons/site_sanctuary.png"),
	"SHRINE": preload("res://Game/UI/Map/Icons/site_shrine.png"),
	"SEAL": preload("res://Game/UI/Map/Icons/site_seal.png"),
	"POI": preload("res://Game/UI/Map/Icons/site_poi.png"),
	"RUIN": preload("res://Game/UI/Map/Icons/site_ruin.png"),
	"ASH_RUIN": preload("res://Game/UI/Map/Icons/site_ash_ruin.png"),
	"BATTLEFIELD": preload("res://Game/UI/Map/Icons/site_battlefield.png"),
	"TOMB": preload("res://Game/UI/Map/Icons/site_tomb.png"),
	"WOUND": preload("res://Game/UI/Map/Icons/site_wound.png"),
	"LAVA_POOL": preload("res://Game/UI/Map/Icons/site_lava_pool.png"),
	"VOLCANIC_VENT": preload("res://Game/UI/Map/Icons/site_volcanic_vent.png"),
}

static var _ranks: Dictionary[String, int] = _ranked()


## The icon of [param kind]; a kind added on the server since is drawn as a point of interest.
static func icon_of(kind: String) -> Texture2D:
	return _ICONS.get(kind, _ICONS["POI"])


## How early [param kind] gets its room on the map, 0 first.
static func rank_of(kind: String) -> int:
	return _ranks.get(kind, _ranks.size())


static func is_hidden(kind: String, hidden: Array[String]) -> bool:
	for group in hidden:
		if kind in GROUPS.get(group, []):
			return true
	return false


static func _ranked() -> Dictionary[String, int]:
	var ranks: Dictionary[String, int] = {}
	for group in GROUPS:
		for kind: String in GROUPS[group]:
			ranks[kind] = ranks.size()
	return ranks
