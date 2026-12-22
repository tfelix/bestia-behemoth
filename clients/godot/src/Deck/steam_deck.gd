class_name SteamDeck

## Whether the game runs on a Steam Deck. Everything the client does differently there asks [method is_active] first,
## so a desktop PC never sees any of it, not even one with a controller plugged in.

## The LCD and the OLED model, as their firmware names them.
const _MODELS: Array[String] = ["Jupiter", "Galileo"]
const _VENDOR := "Valve"
const _FIRMWARE := "/sys/devices/virtual/dmi/id/"

## Plays the Deck on another machine, for development: [code]godot --path . -- --steam-deck[/code].
const _PRETEND_ARGUMENT := "--steam-deck"

static var _is_active: Variant = null


static func is_active() -> bool:
	if _is_active == null:
		_is_active = _PRETEND_ARGUMENT in OS.get_cmdline_user_args() \
				or _is_deck(_firmware_line("sys_vendor"), _firmware_line("product_name"))
	return _is_active


## What the Deck starts with where the player has not chosen otherwise: its screen is small and close, and it has a
## small graphics chip.
static func apply_defaults(settings: ClientSettings) -> void:
	settings.fullscreen = true
	settings.ui_scale = 1.25
	settings.graphics_quality = GraphicsSettings.Quality.LOW
	settings.render_scale = 0.8


static func _is_deck(vendor: String, model: String) -> bool:
	return vendor == _VENDOR and model in _MODELS


## Empty on every system but Linux.
static func _firmware_line(field: String) -> String:
	if OS.get_name() != "Linux":
		return ""
	# Line by line: these files claim a length of 4096 bytes whatever they hold.
	var file := FileAccess.open(_FIRMWARE + field, FileAccess.READ)
	return file.get_line().strip_edges() if file != null else ""
