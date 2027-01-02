class_name GamePalette
extends Resource

## The colours that mean something in the game rather than dress the interface: money, who is online, which
## channel a chat line came through, which of the player's own creatures a row or a map dot stands for. The
## interface's own colours are the Palette type of [code]Theme/bestia_theme.tres[/code]; a restyle there
## leaves these alone. The one instance is [code]Theme/game_palette.tres[/code].

const _PATH := "res://Theme/game_palette.tres"

static var _current: GamePalette

## Money, and the owner's and the leader's mark.
@export var gold := Color(1.0, 0.82, 0.35)
@export var online := Color(0.42, 0.77, 0.42)
@export var offline := Color(0.42, 0.404, 0.373)

@export_group("Chat")
## Green for the party, violet for the guild and magenta for a whisper, so a line says who heard it before it
## is read. Kept clear of the danger red, the notice yellow and the item blue.
@export var party := Color(0.55, 0.88, 0.55)
## Guild chat, and guild members on the map.
@export var guild := Color(0.8, 0.66, 1.0)
@export var whisper := Color(1.0, 0.45, 0.85)
## Orange, for an announcement to everyone online: in the chat and on its banner.
@export var announcement := Color(0.94, 0.64, 0.37)
## Yellow, for something the player should know but was not refused: a notice rather than a denial.
@export var notice := Color(0.95, 0.82, 0.35)
## Blue, for something of the player's own that can be looked at more closely: the ink the map draws their
## own marks in.
@export var item_link := Color(0.62, 0.85, 1.0)

@export_group("Owned slots")
## The master's colour in the party panel and on the map: the map's own player marker colour.
@export var master_slot := Color(1.0, 0.86, 0.35)
@export var empty_slot := Color(0.45, 0.45, 0.45)
## One per bestia slot, repeating past the end. Saturated, and kept clear of the pale blue of the player's map
## marks.
@export var bestia_slots: Array[Color] = []

@export_group("Cast areas")
## The ground a cast is about to hit: one that cannot hurt the player, and one to step out of.
@export var harmless_cast := Color.WHITE
@export var harmful_cast := Color(1.0, 0.32, 0.24)

@export_group("Move marker")
## What the player may choose for the marker of a click on the ground, by the name kept in the settings. Each needs a
## text [code]SETTINGS_MARKER_<NAME>[/code].
@export var move_marker_colors: Dictionary[String, Color] = {}

@export_group("Own body")
## The ring under the body the player drives, seen when zoomed out.
@export var own_ring := Color(0.97, 0.94, 0.84)


static func current() -> GamePalette:
	if _current == null:
		_current = load(_PATH)
	return _current
