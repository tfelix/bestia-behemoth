extends Resource
class_name ClientSettings

## Everything the client reads out of configuration, in one place.
##
## The exported properties here are the schema: `default_settings.tres` supplies the shipped values
## and `user://settings.json` overrides them by property name, so adding a setting means adding one
## `@export` and nothing else. See [SettingsManager], which owns the loading.

## Bumped when a stored file's shape stops being readable. [SettingsManager] discards a file whose
## version it does not recognise rather than half-applying it.
const FORMAT_VERSION := 1

## Hosts the passkey pages the system browser opens and the endpoints [PasskeyLoginService] calls to
## exchange the resulting one-time code for a signed JWT. The one address a player changes to play on another
## server; see [LoginServer] for what follows from it.
@export var login_server_url: String = "http://localhost:8080"

## The api-server, for when the login server names none; ask [method SessionFlow.api_url] for the one in use. It serves
## the map: tiles, the names on them and the services in them. Its own server,
## apart from the game socket: tiles are bulk PNG traffic with their own caching. Renamed from
## `map_server_url` when the map moved off the zone, so a settings file that still names the zone's old port
## is ignored for this value rather than obeyed.
##
## An IPv4 literal rather than `localhost`, and it is load-bearing rather than cosmetic: Godot resolves
## `localhost` to `::1` first and [HTTPRequest] tries exactly one resolved address, so a server listening on
## 127.0.0.1 only would cost every tile request a connect timeout - a map filling in one row every half
## minute rather than an error.
@export var api_server_url: String = "http://127.0.0.1:8095"

## The game socket [BnetSocket] connects to when the login server names no zone, applied by [ConnectionManager]
## before it dials.
##
## Spelled separately from [member api_server_url] rather than sharing one host, because the two
## reach their server by different clients: .NET's `TcpClient` tries every address a name resolves
## to, so `localhost` is safe here in a way it is not there.
@export var game_server_host: String = "localhost"

@export var game_server_port: int = 8090

## Whether the game socket is encrypted. The client never falls back to an unencrypted one by itself. Off in
## `default_settings.tres`, because a local server has no certificate.
@export var game_server_tls: bool = true

## How much the game socket reports about its traffic: "off", "summary" for one line per second per
## direction, or "detail" to add a line per message for whatever [member net_log_filter] allows.
##
## Summary is the shipped value rather than a debug-only one: one line a second is cheap, and it is
## what turns "it stutters near town" into a figure somebody can read.
@export var net_log_mode: String = "summary"

## Which message types "detail" prints, in the same syntax as zone-server's
## `socket.filter-log-messages`: a bare name allows, a "!" prefix denies, and an empty list allows
## everything. The names are the protobuf field names, so `state_batch` means the same on both
## sides.
##
## The shipped list denies what the server denies, plus the chunk payloads - the traffic that is
## either per-tick, kilobytes at a time or an empty keepalive, and so worth asking for by name rather
## than receiving by default.
@export var net_log_filter: PackedStringArray = PackedStringArray([
	"!state_batch",
	"!ping",
	"!pong",
	"!chunk_data",
	"!chunk_patch",
	"!chunk_static_entities",
	"!chunk_ground_overlay",
])

## Distance (world units) within which the mouse's ground position must be from an entity for
## entity-target skills (AttackResource.target_type ENEMY/FRIENDLY) to visually snap onto it. See
## MouseStateSkillTargeting._update_entity_snap.
@export var skill_target_snap_distance: float = 1.5

@export_group("Audio")

## Linear bus volumes from 0 to 1, read by the AudioManager autoload. One per bus in `default_bus_layout.tres`.
@export_range(0.0, 1.0, 0.01) var master_volume: float = 1.0
@export_range(0.0, 1.0, 0.01) var music_volume: float = 0.7
@export_range(0.0, 1.0, 0.01) var ambience_volume: float = 0.8
@export_range(0.0, 1.0, 0.01) var effects_volume: float = 1.0
@export_range(0.0, 1.0, 0.01) var interface_volume: float = 0.8

@export_group("Video")

## Borderless fullscreen rather than a window, applied by [DisplaySettings].
@export var fullscreen: bool = false

@export var vsync: bool = true

## How large the interface is drawn, applied by [DisplaySettings], which holds it back on a small window.
@export var ui_scale: float = 1.0

## A [enum GraphicsSettings.Quality].
@export var graphics_quality: int = GraphicsSettings.Quality.HIGH

## The share of the window's resolution the 3D picture is rendered at, from 0.5 to 1. The interface stays sharp.
@export var render_scale: float = 1.0

## Whether explosions and earthquakes shake the view, see [CameraShaker].
@export var camera_shake: bool = true

## Whether the camera leans in when the player enters a building, see [method CameraRig.set_indoors].
@export var indoor_zoom: bool = true

## A name out of [member GamePalette.move_marker_colors], drawn by [MoveMarker].
@export var move_marker_color: String = "gold"

## An [enum OwnHighlight.Style], what marks the player's own body when zoomed out.
@export var own_highlight: int = OwnHighlight.Style.RING_AND_OUTLINE

@export_group("Language")

## A locale code such as "de", applied by [LanguageSettings]. Empty follows the system's language.
@export var language: String = ""

@export_group("Chat")

## Masks bad words in chat, letters and the guild message, see [ChatFilter].
@export var chat_filter_enabled: bool = true

@export_group("Privacy")

## Sends errors, the log and technical data on their own; see [CrashReports].
@export var send_crash_reports: bool = true

## Whether the first start already said that crash reports are sent.
@export var crash_report_notice_shown: bool = false
