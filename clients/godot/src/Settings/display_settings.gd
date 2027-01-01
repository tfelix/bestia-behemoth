class_name DisplaySettings

## Applies the display settings of [ClientSettings] (window mode, vsync, interface scale) to the window: once at launch, so the saved
## choices take hold before anybody opens the settings, and again on every change made there.

## The interface is laid out for at least this much room, so a large scale on a small window is held back.
const _MIN_LAYOUT_SIZE := Vector2(1024, 640)

static var _launched := false


## For the main menu, which is shown again after every logout.
static func apply_at_launch() -> void:
	if _launched:
		return
	_launched = true
	apply()
	GraphicsSettings.apply()
	_window().size_changed.connect(apply_ui_scale)
	# Both can mean another screen. Nothing tells of a window dragged to one, but the mouse then enters it anew.
	_window().size_changed.connect(_cap_frame_rate)
	_window().mouse_entered.connect(_cap_frame_rate)


static func apply() -> void:
	var settings := SettingsManager.get_instance()
	DisplayServer.window_set_mode(
		DisplayServer.WINDOW_MODE_FULLSCREEN if settings.fullscreen else DisplayServer.WINDOW_MODE_WINDOWED
	)
	# Mailbox rather than plain vsync: it still never tears, but shows the newest finished frame instead of queueing
	# them, which takes frames of lag off anything that follows the mouse, like the move marker. A driver without it
	# falls back to plain vsync.
	DisplayServer.window_set_vsync_mode(
		DisplayServer.VSYNC_MAILBOX if settings.vsync else DisplayServer.VSYNC_DISABLED
	)
	_cap_frame_rate()
	apply_ui_scale()


static func apply_ui_scale() -> void:
	var window := _window()
	var factor := ui_scale_for(Vector2(window.size), SettingsManager.get_instance().ui_scale)
	# Setting it reports a size change, which leads back here.
	if not is_equal_approx(window.content_scale_factor, factor):
		window.content_scale_factor = factor


## Mailbox by itself lets the machine draw as many frames as it can, most of which are never shown.
static func _cap_frame_rate() -> void:
	Engine.max_fps = frame_cap_for(SettingsManager.get_instance().vsync, DisplayServer.screen_get_refresh_rate())


## The frame rate to stop at, 0 for none. A [param refresh_rate] the system does not know comes as a negative number.
static func frame_cap_for(vsync: bool, refresh_rate: float) -> int:
	return ceili(refresh_rate) if vsync and refresh_rate > 0.0 else 0


## The [param wanted] scale. Above 1 it is held back to what leaves the layout enough room in the window.
static func ui_scale_for(window_size: Vector2, wanted: float) -> float:
	var room := window_size / _MIN_LAYOUT_SIZE
	return clampf(wanted, 0.5, maxf(1.0, minf(room.x, room.y)))


static func _window() -> Window:
	return (Engine.get_main_loop() as SceneTree).root
