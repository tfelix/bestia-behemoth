extends Node
## The connection to the zone: opens and authenticates the socket, keeps it alive, sends messages, and hands
## every received one to whoever subscribed to its type with [method on].
##
## An autoload: the connection outlives every scene, from login to the world and back. What a login does with it -
## signing in, reconnecting, which scene comes next - is [member session]'s. What a message asks the zone for is the
## business of the requests class of its area ([GuildRequests], [ItemRequests], ...), which build it and call
## [method send].

## Emitted once the zone has accepted this connection.
signal authenticated()
## The socket closed. [param reason] is the zone's, empty when it named none.
signal closed(reason: String, was_authenticated: bool)

enum ConnectionState {DISCONNECTED, CONNECTED_NOT_AUTHED, CONNECTED_AUTHED}

## BnetSocket's ConnectionStatus, which C# declares outside any class and so GDScript cannot name.
enum SocketStatus {DISCONNECTED, CONNECTED, CONNECTING}

## Login, reconnect and the scene changes around them.
@export var session: SessionFlow

## Watches the terrain stream and drives SceneManager's loading screen while the world arrives. Here rather than in
## Game.tscn because it has to outlive it: the watch starts before the game scene exists, and a teleport restarts it
## with no scene change at all.
@export var world_load: WorldLoadWatcher

## Client-side terrain streaming: reconciles chunk manifests, decodes payloads, applies patches. It subscribes to the
## socket itself, which is why the map messages never reach [method on]'s subscribers.
##
## Typed as Node so a probe can put a fake in its place.
@export var chunk_stream: Node

## Integrates WeatherSMSG into the global shader parameters the terrain shader reads. Outlives the Game scene for the
## reason the stream does: weather arrives whenever the server sends it, also while a master is being chosen.
@export var weather: Node

## The world calendar, anchored by WorldInfoSMSG and run forward locally. The world info arrives on authentication,
## before a master has been picked, so the HUD clock connects to [signal WorldClock.TimeChanged] and calls
## PublishNow() once.
@export var world_clock: Node

@export var _socket: BnetSocket
@export var _ping_timer: Timer

## Smoothed round trip to the server, in milliseconds, or -1 before the first measurement.
##
## Measured without any help from the protocol: Ping and Pong carry nothing, because the client is the one that
## knows when it sent the ping. One ping is in flight at a time, so a single send time is enough to attribute the
## answer - a stale pong with nothing outstanding is ignored rather than timed against the wrong ping.
## [member rtt_ms] is the raw last sample this is smoothed from.
##
## Exponentially smoothed, because a single sample is mostly scheduler noise. [member latency_jitter_msec] is the
## mean deviation from that average, which is the number that says whether a walk should look smooth.
var latency_msec: float = -1.0
var latency_jitter_msec: float = 0.0

## Round trip of the last answered ping, or -1 before the first pong.
var rtt_ms: int = -1

const _LATENCY_SMOOTHING: float = 0.2

## With a ping every 5 s, a dead connection is given up 10 to 15 s after the zone was last heard. The operating system
## takes up to a quarter of an hour.
const _MAX_UNANSWERED_PINGS := 2

var _connection_state: ConnectionState = ConnectionState.DISCONNECTED
var _ping_sent_at_ms: int = -1

## Pings sent since the last message of any kind arrived.
var _unanswered_pings: int = 0

## Signed JWT from the login server, sent to the zone in the handshake. Empty for the intro's local zone.
var _login_token: String = ""

## Credential for this client's REST calls, handed over by the zone in AuthenticationSuccess.
var _http_ticket: String = ""

## The user signal [method on] made for each message type.
var _signal_names: Dictionary[Script, StringName] = {}

## Per concrete message script, the signals one of its messages goes out on: every subscribed type it is an
## instance of. Worked out on the first arrival and forgotten whenever [method on] subscribes a new type.
var _routes: Dictionary[Script, Array] = {}


func _ready() -> void:
	# Wired from here rather than in each child's _ready: a child coming up inside an autoload's own _ready() cannot
	# rely on that autoload's global name being bound yet.
	chunk_stream.Attach(_socket)
	# Terrain streaming is network traffic, so it answers to the same setting the socket does.
	chunk_stream.VerboseChunkLog = SettingsManager.get_instance().net_log_mode == "detail"
	weather.Attach(_socket)
	chunk_stream.Weather = weather
	world_clock.Attach(_socket)
	# The ground marks fade on the world's calendar, so the stream reads the second off this clock.
	chunk_stream.AttachClock(world_clock)

	session.attach(self)
	world_load.attach(self)


## The signal every received message of [param type] goes out on, subclasses included:
## [code]ConnectionManager.on(ShopOfferSMSG).connect(_on_shop_offer)[/code]. A freed subscriber is disconnected
## by Godot, as from any signal.
func on(type: Script) -> Signal:
	var signal_name: StringName = _signal_names.get(type, &"")
	if signal_name == &"":
		signal_name = StringName("received_" + type.resource_path.get_file().get_basename())
		if has_user_signal(signal_name):
			signal_name = StringName("%s_%d" % [signal_name, type.get_instance_id()])
		add_user_signal(signal_name, [{"name": "message", "type": TYPE_OBJECT}])
		_signal_names[type] = signal_name
		_routes.clear()
	return Signal(self, signal_name)


## Sends [param message] to the zone. Refused with an error until the zone has accepted the connection, in a
## release build too.
func send(message: Object) -> void:
	if not is_ready_to_send():
		push_error("ConnectionManager: not authenticated, dropped %s" % message)
		return
	_socket.SendMessage(message)


func is_ready_to_send() -> bool:
	return _connection_state == ConnectionState.CONNECTED_AUTHED


func is_disconnected() -> bool:
	return _connection_state == ConnectionState.DISCONNECTED


## Connects to the zone at [param host] and signs in there with [param login_token].
func connect_to_zone(login_token: String, host: String, port: int, use_tls: bool) -> void:
	assert(is_disconnected())
	_login_token = login_token
	_socket.ServerName = host
	_socket.Port = port
	_socket.UseTls = use_tls
	_apply_net_log_settings()
	_socket.ConnectToServer()


## Connects to the zone [param intro_connector] runs inside the client, for the intro.
func connect_to_intro(intro_connector: IntroConnector) -> void:
	assert(is_disconnected())
	_login_token = ""
	_apply_net_log_settings()
	intro_connector.Connect(_socket)


func disconnect_from_server() -> void:
	_socket.DisconnectFromServer()


## Credential for this client's REST calls, or empty before the zone has authenticated this connection.
##
## Not the login JWT: that token expires an hour after the login server issued it, and the socket only judges it
## once at the handshake - so the game carried on working while every map request came back 401. The zone mints
## this one per connection and forgets it when the connection goes, so it cannot expire under a playing client.
func http_ticket() -> String:
	return _http_ticket


## The server tick of the state batch being handled, or of the last one; 0 before the first. Lets a correction line
## set the server's time between two messages beside the client's.
func server_tick() -> int:
	return _socket.LastServerTick


## What the state batch being handled describes, in the server's milliseconds; 0 before the first.
func server_time() -> float:
	return _socket.LastServerTime


## The server time other entities are drawn at in this frame, or 0 before any is known. See ServerClock.
func playback_time() -> float:
	return _socket.PlaybackTime()


func _apply_net_log_settings() -> void:
	var settings := SettingsManager.get_instance()
	_socket.NetLogMode = settings.net_log_mode
	_socket.NetLogFilter = settings.net_log_filter


func _on_bnet_socket_message_received(message: Object) -> void:
	_unanswered_pings = 0
	if message is AuthenticationSuccess:
		assert(_connection_state == ConnectionState.CONNECTED_NOT_AUTHED)
		_connection_state = ConnectionState.CONNECTED_AUTHED
		_http_ticket = message.HttpTicket
		# The zone closes a connection that is silent for 30 s, so an idle player must still ping.
		_ping_timer.start()
		authenticated.emit()
	elif message is Pong:
		_on_pong()
	else:
		_dispatch(message)


func _dispatch(message: Object) -> void:
	var script: Script = message.get_script()
	if not _routes.has(script):
		var names: Array[StringName] = []
		for type in _signal_names:
			if is_instance_of(message, type):
				names.append(_signal_names[type])
		_routes[script] = names

	var routes: Array = _routes[script]
	for signal_name in routes:
		emit_signal(signal_name, message)

	# Nobody listening is normal: a window that is closed does not subscribe. The map messages have subscribers on
	# the socket itself.
	if routes.is_empty() and _socket.NetLogMode == "detail" and not message is MapSMSG:
		print("ConnectionManager: no subscriber for %s" % message)


## Times the round trip against the ping this answers.
##
## A pong with nothing outstanding is dropped: it is either a duplicate or the answer to a ping whose send time a
## reconnect has already discarded, and timing it would report a round trip of however long the client has run.
func _on_pong() -> void:
	if _ping_sent_at_ms < 0:
		return

	rtt_ms = Time.get_ticks_msec() - _ping_sent_at_ms
	_ping_sent_at_ms = -1

	var sample := float(rtt_ms)

	if latency_msec < 0.0:
		latency_msec = sample
		latency_jitter_msec = 0.0
		return

	latency_jitter_msec = lerpf(latency_jitter_msec, absf(sample - latency_msec), _LATENCY_SMOOTHING)
	latency_msec = lerpf(latency_msec, sample, _LATENCY_SMOOTHING)


func _on_bnet_socket_connection_status_changed(status: SocketStatus) -> void:
	match status:
		SocketStatus.DISCONNECTED:
			var was_authenticated := is_ready_to_send()
			_connection_state = ConnectionState.DISCONNECTED
			_ping_timer.stop()
			# A measurement belongs to the connection it was taken on; the next one starts over.
			rtt_ms = -1
			_ping_sent_at_ms = -1
			_unanswered_pings = 0
			latency_msec = -1.0
			latency_jitter_msec = 0.0
			# The zone forgot this ticket the moment the socket died, so holding on to it would only let the map
			# present a credential that is already refused.
			_http_ticket = ""
			closed.emit(_socket.LastDisconnectReason, was_authenticated)
		SocketStatus.CONNECTED:
			if _connection_state == ConnectionState.DISCONNECTED:
				_connection_state = ConnectionState.CONNECTED_NOT_AUTHED
				# Authentication also carries the protocol version; the zone refuses any other.
				var auth := Authentication.new()
				auth.Token = _login_token
				auth.ClientVersion = SettingsManager.VERSION
				_socket.SendMessage(auth)
		SocketStatus.CONNECTING:
			pass


func _on_ping_timer_timeout() -> void:
	if not is_ready_to_send():
		return

	# Behind the loading screen silence says nothing: a load stalls this client, and a zone node that is away
	# answers nobody until it is back.
	if SceneManager.is_changing_scene():
		_unanswered_pings = 0
	if _unanswered_pings >= _MAX_UNANSWERED_PINGS:
		push_warning("ConnectionManager: no answer to the last %d pings, giving up on the connection" % _unanswered_pings)
		disconnect_from_server()
		return

	_unanswered_pings += 1
	_ping_sent_at_ms = Time.get_ticks_msec()
	_socket.SendMessage(Ping.new())
