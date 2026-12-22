extends Control

@onready var _version_label = %VersionLabel
@onready var _login_button = %LoginButton
@onready var _status_label = %StatusLabel
@onready var _cancel_login_button = %CancelLoginButton
@onready var _sign_out_button = %SignOutButton
@onready var _intro_button = %IntroButton

const GITHUB_URL := "https://github.com/tfelix/bestia-behemoth"
const DISCORD_URL := "https://discord.gg/CJu9xjWy27"

## `--intro` starts the intro once per launch, for screenshots and the smoke test. Not again on coming back here.
static var _intro_argument_used := false


## Before the children are ready, so the text they set up is already in the player's language.
func _enter_tree() -> void:
	LanguageSettings.apply_at_launch()


func _ready() -> void:
	DisplaySettings.apply_at_launch()
	CrashReports.install(get_tree())
	DeckControls.install(get_tree())
	ConnectionManager.disconnect_from_server()
	_version_label.text = SettingsManager.VERSION
	_reset_buttons()

	ConnectionManager.session.passkey_browser_opened.connect(_on_passkey_browser_opened)
	ConnectionManager.session.passkey_login_failed.connect(_on_passkey_login_failed)
	ConnectionManager.session.session_resume_unavailable.connect(_on_session_resume_unavailable)
	ConnectionManager.session.stored_session_refused.connect(_on_stored_session_refused)
	# The button already offers to play; this only takes that back if the server no longer has the session.
	if ConnectionManager.session.has_stored_session():
		ConnectionManager.session.check_stored_session()

	if "--intro" in OS.get_cmdline_user_args() and not _intro_argument_used:
		_intro_argument_used = true
		if "--smoke" in OS.get_cmdline_user_args():
			# On the root rather than in a scene, so it lives through every scene change of the run.
			var smoke := "res://Deck/deck_smoke.gd" if SteamDeck.is_active() else "res://Intro/intro_smoke.gd"
			get_tree().root.add_child.call_deferred((load(smoke) as GDScript).new())
		_on_intro_button_pressed.call_deferred()


func _on_quit_button_pressed() -> void:
	get_tree().root.propagate_notification(NOTIFICATION_WM_CLOSE_REQUEST)
	get_tree().quit()


func _on_settings_button_pressed() -> void:
	SceneManager.goto_scene("res://Menu/Settings/Settings.tscn")


func _on_credits_button_pressed() -> void:
	SceneManager.goto_scene("res://Menu/Credits/Credits.tscn")


func _on_github_button_pressed() -> void:
	OS.shell_open(GITHUB_URL)


func _on_discord_button_pressed() -> void:
	OS.shell_open(DISCORD_URL)


## One button for both signing in and signing up: the page that opens in the browser offers a
## passkey, account creation and recovery side by side, so the choice is made there rather than here.
##
## A stored session skips all of that, which is the ordinary case after the first run: the button then reads "Play".
func _on_login_button_pressed() -> void:
	_set_buttons_disabled(true)

	if ConnectionManager.session.has_stored_session():
		_show_status("MAIN_MENU_SIGNING_IN")
		ConnectionManager.session.resume_session()
	else:
		_show_status("MAIN_MENU_OPENING_BROWSER")
		ConnectionManager.session.login_with_passkey()


## A menu entry for testing the intro. It moves before sign-in once the intro is finished.
func _on_intro_button_pressed() -> void:
	_set_buttons_disabled(true)
	ConnectionManager.session.start_intro()


## Wanted on a shared machine: the stored session is what lets anyone who sits down here start the game
## as this account, so there has to be a way to take it away.
func _on_sign_out_button_pressed() -> void:
	ConnectionManager.session.sign_out()
	_reset_buttons()
	Notices.info("MAIN_MENU_SIGNED_OUT")


func _on_cancel_login_button_pressed() -> void:
	ConnectionManager.session.cancel_passkey_login()


## The browser is a separate window that may well be behind the game, so say where the player has to
## look. Nothing else in the menu can report on a ceremony happening outside the process.
func _on_passkey_browser_opened() -> void:
	_show_status("MAIN_MENU_FINISH_PASSKEY")
	_cancel_login_button.visible = true


func _on_passkey_login_failed(reason: String) -> void:
	_reset_buttons()
	Notices.error(reason, "MAIN_MENU_SIGN_IN_FAILED")


## The stored session is gone. The player asked to sign in and still wants to get in, so carry straight
## on into the browser rather than making them press the same button twice.
func _on_session_resume_unavailable() -> void:
	_show_status("MAIN_MENU_OPENING_BROWSER")
	ConnectionManager.session.login_with_passkey()


## Only while nothing is in flight: a login that started meanwhile ends in its own way.
func _on_stored_session_refused() -> void:
	if not _login_button.disabled:
		_reset_buttons()


func _show_status(text: String) -> void:
	_status_label.text = text
	_status_label.visible = true


func _reset_buttons() -> void:
	_set_buttons_disabled(false)
	_cancel_login_button.visible = false
	var signed_in: bool = ConnectionManager.session.has_stored_session()
	_login_button.text = "MAIN_MENU_PLAY" if signed_in else "MAIN_MENU_SIGN_IN"
	_sign_out_button.visible = signed_in
	_status_label.visible = false


func _set_buttons_disabled(disabled: bool) -> void:
	_login_button.disabled = disabled
	_intro_button.disabled = disabled
	_sign_out_button.disabled = disabled
