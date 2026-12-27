class_name SessionFlow
extends Node
## One login, from the passkey to the world and back: which scene comes next, when a dropped socket is reopened, and
## what this login keeps that no scene may own.
##
## Part of the ConnectionManager autoload, as [member ConnectionManager.session], because a login outlives every scene
## just as the connection does. The connection itself only opens, authenticates and closes; everything a player sees
## of that happening is decided here.

## Emitted once the system browser has been opened for a passkey login, so the UI can offer a way out of a wait that
## is otherwise entirely off-screen.
signal passkey_browser_opened()
## Emitted when a passkey login ends without a token. Carries a message meant for the player.
signal passkey_login_failed(reason: String)
## Emitted when a stored session could not be resumed and has been discarded, so the browser is the only way left in.
## Not an error: this is what the end of a token's life looks like.
signal session_resume_unavailable()
## Emitted when the stored session turned out to be dead and was discarded, found by [method check_stored_session].
signal stored_session_refused()
## Emitted when the game cannot start because a new world is being born. The stored session is kept.
signal world_rebirth_underway()
## The server closed the connection because the world ended, while the final sequence plays on.
signal world_ended

enum ConnectionError {NO_ERROR, ZONE_CONNECTION_LOST, PROTOCOL_MISMATCH}

@export var _passkey_login: PasskeyLoginService

var last_connection_error: ConnectionError = ConnectionError.NO_ERROR

var selected_master_info: MasterInfo = null

## From the first SelfSMSG; 0 before it. A loot claim names the accounts that may pick a drop up.
var account_id: int = 0

## The last report of what the owned bestias did while the master was away. Kept, because it arrives with the login
## and may come before the window that shows it exists.
var last_away_report: AwayReportSMSG = null

## The intro's link to its zone while the intro runs; its [code]Cue[/code] signal carries the story's effects to
## [code]intro_stage.gd[/code].
var intro_connector: IntroConnector = null

const _GAME_SCENE := "res://Game/Game.tscn"
const _INTRO_SCENE := "res://Intro/IntroGame.tscn"
const _MAIN_SCENE := "res://Menu/Main/Main.tscn"
const _MASTER_SELECT_SCENE := "res://Menu/MasterSelect/MasterSelect.tscn"
const _CREATE_MASTER_SCENE := "res://Menu/CreateNewMaster/CreateNewMaster.tscn"
const _REBIRTH_SCENE := "res://Menu/Rebirth/Rebirth.tscn"

# A socket that drops in the world is reopened without asking: the node may have restarted, or the login server may
# send this account to another node now.
const _MAX_RECONNECT_ATTEMPTS := 5
const _RECONNECT_WAIT_SEC := 2.0

var _connection: Node = null

# Signed JWT obtained from the login server, handed to the connection for the zone's handshake.
var _login_token: String = ""

## True while the intro runs against the zone inside the client.
var _in_intro: bool = false

## The intro ends in the creation of a master. Stays set until a login gets there, as that may take a passkey first.
var _creates_master_next: bool = false

## The stored session is being resumed straight from the intro, with no menu on screen to hear of a failure.
var _resuming_from_intro: bool = false

# Set while we deliberately drop the connection (logout to main menu) so the close routes to the main menu instead of
# the "connection lost" screen.
var _intentional_disconnect: bool = false

var _reconnecting: bool = false
var _reconnect_attempts: int = 0

# True from the master select until the socket closes; [member selected_master_info] outlives both.
var _master_entered_world: bool = false

# Set once the final sequence started, so the world end's disconnect leaves the player on it instead of the
# "connection lost" screen.
var _world_end_seen: bool = false


## Called by ConnectionManager from its _ready, for the reason it wires its other children there.
func attach(connection: Node) -> void:
	_connection = connection
	connection.authenticated.connect(_on_authenticated)
	connection.closed.connect(_on_closed)
	# Subscribed before any scene exists, so these run ahead of every other subscriber to the same messages.
	connection.on(SelfSMSG).connect(_on_self)
	connection.on(AwayReportSMSG).connect(func(message: AwayReportSMSG) -> void: last_away_report = message)
	connection.on(WorldEndSMSG).connect(func(_message: WorldEndSMSG) -> void: _world_end_seen = true)
	connection.on(WorldHoldSMSG).connect(_on_world_hold)
	# Sent once on connect, before any crafting window can exist to receive it.
	connection.on(MaterialAxesSMSG).connect(func(message: MaterialAxesSMSG) -> void: CraftAxes.store(message.AxesByItemId))


## Signs in with a passkey. The system browser does the WebAuthn ceremony and hands back a one-time code, which
## [PasskeyLoginService] exchanges for a signed JWT.
##
## This is also how a new account is made: the page offers signing in, creating an account and recovering one, so the
## menu needs no separate entry point for registration.
func login_with_passkey() -> void:
	assert(_connection.is_disconnected())
	last_connection_error = ConnectionError.NO_ERROR
	_passkey_login.StartLogin(SettingsManager.get_instance().login_server_url)


## Whether a stored session exists, i.e. whether signing in can skip the browser.
func has_stored_session() -> bool:
	return _passkey_login.HasStoredSession(SettingsManager.get_instance().login_server_url)


## Asks the login server in the background whether the stored session still works, without spending it. Ends in
## [signal stored_session_refused] if not, and in nothing for a live session or an unreachable server.
func check_stored_session() -> void:
	_passkey_login.CheckStoredSession(SettingsManager.get_instance().login_server_url)


## Uses the stored session instead of the browser. Ends in the same place a passkey login does, or in
## [signal session_resume_unavailable] if the server would not take the token.
func resume_session() -> void:
	assert(_connection.is_disconnected())
	last_connection_error = ConnectionError.NO_ERROR
	_passkey_login.TryResume(SettingsManager.get_instance().login_server_url)


## The api-server that belongs to the login in use.
func api_url() -> String:
	return LoginServer.api_url(_passkey_login.ApiUrl)


## Discards the stored session here and on the server, so the next start needs a passkey again.
func sign_out() -> void:
	_passkey_login.SignOut(SettingsManager.get_instance().login_server_url)


## Abandons an in-flight passkey login. The browser tab is left alone - we cannot close it, and the login session
## expires on the server by itself.
func cancel_passkey_login() -> void:
	_passkey_login.Cancel()


## Starts the intro offline: the socket talks to a zone inside the client, and the premade master enters its world
## without a login or master selection.
func start_intro() -> void:
	last_connection_error = ConnectionError.NO_ERROR
	_login_token = ""
	_in_intro = true

	# The intro's hints show on every run, without asking first.
	TutorialProgress.reset(login_account_key(), current_master_key())
	TutorialProgress.set_enabled(login_account_key(), current_master_key(), true)

	intro_connector = IntroConnector.new()
	_connection.connect_to_intro(intro_connector)
	await _connection.authenticated
	_enter_world(intro_connector.Master(), _INTRO_SCENE)


## Leaves the intro for the creation of the player's own master, by way of the main menu if they have to sign in.
func finish_intro() -> void:
	_creates_master_next = true
	_resuming_from_intro = has_stored_session()
	disconnect_to_main_menu()


## Enters the world as [param master_info].
func select_bestia_master(master_info: MasterInfo) -> void:
	_enter_world(master_info, _GAME_SCENE)


## Deliberately disconnects and returns to the main menu (used by the logout flow), bypassing the connection-lost
## screen.
func disconnect_to_main_menu() -> void:
	_intentional_disconnect = true
	_connection.disconnect_from_server()


## The screen that waits out a new world's birth and tries again by itself. Stays put when already on it.
func goto_rebirth() -> void:
	if get_tree().current_scene != null and get_tree().current_scene.scene_file_path == _REBIRTH_SCENE:
		return
	SceneManager.goto_scene(_REBIRTH_SCENE)


## The signed-in account, from the login token's subject. Unlike [member account_id] it is known in the menus, before a
## master enters the world. Empty before a login.
func login_account_key() -> String:
	if _in_intro:
		return "intro"
	var parts := _login_token.split(".")
	if parts.size() != 3:
		return ""
	var payload := parts[1].replace("-", "+").replace("_", "/")
	payload += "=".repeat((4 - payload.length() % 4) % 4)
	var claims = JSON.parse_string(Marshalls.base64_to_utf8(payload))
	return str(claims.get("sub", "")) if claims is Dictionary else ""


## The key a master's local files are saved under. The intro has its own, so it never touches a real master's.
func current_master_key() -> String:
	if _in_intro:
		return "intro"
	if selected_master_info == null:
		return ""
	return str(selected_master_info.MasterId)


func _enter_world(master_info: MasterInfo, scene_path: String) -> void:
	selected_master_info = master_info
	_master_entered_world = true
	var msg := SelectMasterCMSG.new()
	msg.MasterId = master_info.MasterId
	_connection.send(msg)

	# The transition first: goto_scene returns at its first await, so the watch is armed well before the fade reaches
	# black and the loading screen comes up out of it rather than over the menu.
	SceneManager.goto_scene(scene_path)
	_connection.world_load.begin()


## Shared tail of every login method. The zone only ever sees a signed JWT, so how it was obtained - passkey, later a
## wallet signature - stops mattering here.
func _accept_login_token(token: String) -> void:
	_login_token = token
	if not _reconnecting:
		# The next scene stays blocked until the zone confirms the login.
		SceneManager.goto_scene(_CREATE_MASTER_SCENE if _creates_master_next else _MASTER_SELECT_SCENE, true)
		_creates_master_next = false
		_resuming_from_intro = false
		# A real round trip to the zone, and nothing about it is measurable from here - so a caption and no figure.
		# Taken down again in _on_authenticated, which unblocks the transition.
		SceneManager.show_loading("SESSION_SIGNING_IN")
	_connect_to_zone()


func _connect_to_zone() -> void:
	var settings := SettingsManager.get_instance()
	var endpoint := ZoneEndpoint.parse(
		_passkey_login.ZoneEndpoint, LoginServer.fallback_zone_host(), settings.game_server_port)
	_connection.connect_to_zone(_login_token, endpoint.host, endpoint.port, settings.game_server_tls)


func _on_authenticated() -> void:
	if _reconnecting:
		# Back into the world as the same master; the scene is loaded anew, as after a master select.
		_reconnecting = false
		_enter_world(selected_master_info, _GAME_SCENE)
		return
	SceneManager.unblock_transition()
	SceneManager.hide_loading()
	# The intro signs in to a zone inside the client, which is nothing to announce; start_intro enters its world.
	if not _in_intro:
		Notices.success("SESSION_SIGNED_IN")


func _on_self(message: SelfSMSG) -> void:
	account_id = message.AccountId
	# In the world again: the next drop gets its full number of attempts.
	_reconnect_attempts = 0


func _on_world_hold(message: WorldHoldSMSG) -> void:
	# The zone node that plays this master is away. The socket stays.
	if message.Held:
		SceneManager.show_loading("SESSION_WORLD_HELD")
	elif _master_entered_world and not _in_intro:
		# The node is back and kept no session: the same master enters its world anew, on this socket.
		_enter_world(selected_master_info, _GAME_SCENE)
	else:
		SceneManager.hide_loading()


func _on_closed(reason: String, was_authenticated: bool) -> void:
	var was_in_world := was_authenticated and not _in_intro
	_master_entered_world = false
	_in_intro = false
	# Nothing is going to finish loading now, and the scene change below is to a menu the player has to be able to
	# use. Covers the sign-in screen too, which this same socket may have raised.
	_connection.world_load.abort()

	if _intentional_disconnect:
		# Player-initiated logout: go home quietly instead of showing "connection lost".
		_intentional_disconnect = false
		_reconnecting = false
		_reconnect_attempts = 0
		if _resuming_from_intro:
			resume_session()
		else:
			SceneManager.goto_scene(_MAIN_SCENE)
	elif _should_reconnect(reason, was_in_world):
		_reconnect_or_give_up()
	elif reason == "PROTOCOL_MISMATCH":
		_goto_connection_lost(ConnectionError.PROTOCOL_MISMATCH)
	elif reason == "WORLD_ENDED" and _world_end_seen:
		_world_end_seen = false
		world_ended.emit()
	elif reason in ["WORLD_ENDED", "SERVER_NOT_READY"]:
		# The zone is restarting into a new world, or still loading one.
		goto_rebirth()
	else:
		_reconnecting = false
		_reconnect_attempts = 0
		_goto_connection_lost(ConnectionError.ZONE_CONNECTION_LOST)


## True for a socket that dropped in the world without the zone naming a reason. A named reason (a kick, a second
## login, an old client) is the zone's decision and is not argued with.
func _should_reconnect(reason: String, was_in_world: bool) -> bool:
	if reason != "" or selected_master_info == null:
		return false
	return (was_in_world or _reconnecting) and has_stored_session()


func _reconnect_or_give_up() -> void:
	if _reconnect_attempts >= _MAX_RECONNECT_ATTEMPTS:
		_give_up_reconnect()
		return

	_reconnecting = true
	_reconnect_attempts += 1
	SceneManager.show_loading(tr("SESSION_RECONNECTING") % [_reconnect_attempts, _MAX_RECONNECT_ATTEMPTS])
	await get_tree().create_timer(_RECONNECT_WAIT_SEC * _reconnect_attempts).timeout

	# A new token: the old one is spent, and the login server names the node to go to now.
	if _reconnecting:
		_passkey_login.TryResume(SettingsManager.get_instance().login_server_url)


func _give_up_reconnect() -> void:
	_reconnecting = false
	_reconnect_attempts = 0
	SceneManager.hide_loading(false)
	_goto_connection_lost(ConnectionError.ZONE_CONNECTION_LOST)


## Back to the main menu, where a popup says why; it waits for the menu to be revealed.
func _goto_connection_lost(last_error: ConnectionError) -> void:
	last_connection_error = last_error
	SceneManager.goto_scene(_MAIN_SCENE)
	if last_error == ConnectionError.PROTOCOL_MISMATCH:
		Notices.ask(Notices.Kind.ERROR, "SESSION_CLIENT_OUTDATED_TITLE", "SESSION_CLIENT_OUTDATED_TEXT")
	else:
		Notices.ask(Notices.Kind.ERROR, "SESSION_CONNECTION_LOST_TITLE", "SESSION_CONNECTION_LOST_TEXT")


func _on_passkey_awaiting_browser() -> void:
	passkey_browser_opened.emit()


func _on_passkey_login_succeeded(token: String) -> void:
	_accept_login_token(token)


func _on_passkey_login_failed(reason: String) -> void:
	printerr("SessionFlow: passkey login failed: ", reason)
	if _reconnecting:
		# The login server may be restarting too.
		_reconnect_or_give_up()
		return
	if _resuming_from_intro:
		_resuming_from_intro = false
		SceneManager.goto_scene(_MAIN_SCENE)
		Notices.error(reason, "MAIN_MENU_SIGN_IN_FAILED")
		return
	passkey_login_failed.emit(reason)


func _on_passkey_resume_unavailable() -> void:
	if _reconnecting:
		_give_up_reconnect()
		return
	if _resuming_from_intro:
		_resuming_from_intro = false
		SceneManager.goto_scene(_MAIN_SCENE)
		return
	session_resume_unavailable.emit()


func _on_passkey_stored_session_refused() -> void:
	stored_session_refused.emit()


func _on_passkey_world_rebirth() -> void:
	_resuming_from_intro = false
	_reconnecting = false
	_reconnect_attempts = 0
	world_rebirth_underway.emit()
	goto_rebirth()
