class_name Chat
extends Control

## The cursor came to rest on an item named in a line. Which window shows its details is [code]ui.gd[/code]'s
## to decide, the same way it owns the map popups.
signal item_hovered(item: ItemResource)
signal item_hover_ended()

@onready var chat_input: LineEdit = %ChatInput
@onready var lines_container: VBoxContainer = %Lines
@onready var scroll_container: ScrollContainer = %Scroll
@onready var chat_mode_option: OptionButton = %ChatMode
@onready var user_whisper_input: LineEdit = %UserWhisper
@onready var _tabs: TabBar = %Tabs
@onready var _chat_panel: PanelContainer = %PanelContainer
@onready var _bestia_log: PanelContainer = %BestiaLog
@onready var _bottom: Control = %Bottom

@export_range(0, 150, 1) var max_chat_lines: int = 100
@export var max_chat_history: int = 10
## Seconds the chat keeps its frame once the pointer has left it and nothing in it has the keyboard.
@export var idle_delay := 3.5
## Seconds the frame takes to fade, leaving only the lines over the world.
@export var fade_duration := 1.5
## Seconds the frame takes to come back on hover or typing.
@export var wake_duration := 0.15

var _history: Array[String] = []
var _history_index: int = -1

## The line the cursor is currently over an item in. Kept because a line freed under the cursor never fires
## [signal RichTextLabel.meta_hover_ended], and two things free one: /clear and the [member max_chat_lines]
## trim - either of which would otherwise leave the details showing for the rest of the session.
var _hovered_line: RichTextLabel = null

var _framed := true
var _idle_left := 0.0
var _frame_tween: Tween

## Maps ChatMode OptionButton index to Protocol.Mode enum int values (Party=0, Guild=1, Whisper=2, Public=3).
## Index 0=Public(/s), 1=Party(/p), 2=Guild(/g), 3=Whisper(/w)
const BNET_MODE_MAP: Array[int] = [3, 0, 1, 2]
const _WHISPER_MODE_INDEX := 3

## Red, for something that did not happen: a refusal, a failure, an action the server turned down.
const _ERROR_COLOR := Color(0.90, 0.35, 0.35)

## Yellow, for something the player should know but was not refused - a notice rather than a denial.
##
## Distinct from [constant _ERROR_COLOR] because the two read differently at a glance, which is the whole
## value of colouring them at all: red is "that did not happen", yellow is "here is something you need".
const _SYSTEM_COLOR := Color(0.95, 0.82, 0.35)

## Blue, for something of the player's own that can be looked at more closely - the ink the map already draws
## their own marks in.
const _ITEM_COLOR := Color(0.62, 0.85, 1.0)

## Green for the party, violet for the guild and magenta for a whisper, so a line says who heard it before it
## is read. Kept clear of the red, yellow and blue above.
const _PARTY_COLOR := Color(0.55, 0.88, 0.55)
const _GUILD_COLOR := UiStyle.GUILD
const _WHISPER_COLOR := Color(1.0, 0.45, 0.85)

var _whisper_address := WhisperAddressReader.new()

## Who whispered the player last, for /r. Empty until somebody has.
var _last_whisperer := ""


func _ready() -> void:
	add_to_group("world_blocking_ui")
	chat_mode_option.item_selected.connect(_show_name_field_for)
	ConnectionManager.on(ChatSMSG).connect(_on_chat_received)
	ConnectionManager.on(ReadableSMSG).connect(_on_readable_received)
	ConnectionManager.on(AnnouncementSMSG).connect(_on_announcement_received)
	ConnectionManager.on(OperationError).connect(_on_operation_error)
	ConnectionManager.on(OperationSuccess).connect(_on_operation_success)
	ConnectionManager.on(BestiaCaptureSMSG).connect(_on_bestia_capture)
	ConnectionManager.on(JourneyEndedSMSG).connect(_on_journey_ended)
	_tabs.tab_changed.connect(_show_tab)
	_bestia_log.unread_changed.connect(_show_unread)
	_idle_left = idle_delay


func _process(delta: float) -> void:
	if _is_in_use():
		_idle_left = idle_delay
		_show_frame(true)
	elif _framed:
		_idle_left -= delta
		if _idle_left <= 0.0:
			_show_frame(false)


func _is_in_use() -> bool:
	if get_global_rect().has_point(get_global_mouse_position()):
		return true
	if chat_mode_option.get_popup().visible:
		return true
	var focused := get_viewport().gui_get_focus_owner()
	return focused != null and is_ancestor_of(focused)


## Fades everything but the lines themselves: panel backgrounds, tabs, scroll bars and the input row.
func _show_frame(shown: bool) -> void:
	if shown == _framed:
		return
	_framed = shown
	if _frame_tween != null:
		_frame_tween.kill()
	_frame_tween = create_tween().set_parallel()
	var alpha := 1.0 if shown else 0.0
	var duration := wake_duration if shown else fade_duration
	for panel in [_chat_panel, _bestia_log]:
		_frame_tween.tween_property(panel, "self_modulate:a", alpha, duration)
	var parts: Array[Node] = [_tabs, _bottom]
	for scroll in find_children("*", "ScrollContainer", true, false):
		parts.append(scroll.get_v_scroll_bar())
	for part in parts:
		_frame_tween.tween_property(part, "modulate:a", alpha, duration)


## The Bestias tab shows the bestia log in place of the chat lines; typing goes on in either.
func _show_tab(tab: int) -> void:
	_chat_panel.visible = tab == 0
	_bestia_log.visible = tab == 1


## While the Bestias tab is not shown, its title counts what came in, so the master sees there is news.
func _show_unread(count: int) -> void:
	_tabs.set_tab_title(1, tr("CHAT_TAB_BESTIAS_UNREAD") % count if count > 0 else tr("CHAT_TAB_BESTIAS"))


func _input(event):
	if event is InputEventKey and event.pressed:
		if event.keycode == KEY_ENTER:
			# Another text field has the keyboard - the party window's invite field, say - and Enter is its own.
			var focused := get_viewport().gui_get_focus_owner()
			if focused is LineEdit and focused != chat_input and focused != user_whisper_input:
				return
			_handle_enter()
			get_viewport().set_input_as_handled()
		elif chat_input.has_focus() and _history.size() > 0:
			if event.keycode == KEY_UP:
				_history_index = min(_history_index + 1, _history.size() - 1)
				chat_input.text = _history[_history_index]
				chat_input.caret_column = chat_input.text.length()
				get_viewport().set_input_as_handled()
			elif event.keycode == KEY_DOWN:
				_history_index -= 1
				if _history_index < 0:
					_history_index = -1
					chat_input.text = ""
				else:
					chat_input.text = _history[_history_index]
					chat_input.caret_column = chat_input.text.length()
				get_viewport().set_input_as_handled()


func _handle_enter() -> void:
	if chat_input.has_focus():
		if chat_input.text == "":
			chat_input.release_focus()
		else:
			_handle_chat_send()
	else:
		chat_input.call_deferred("grab_focus")

## Handles sending chat. Mode-switch prefixes (/s /p /g /w /r) update the UI and strip
## the prefix before sending. Plain /commands are passed as-is; ToEnvelope() in
## ChatCMSG.cs detects the leading slash and overrides the mode to Command(7).
func _handle_chat_send() -> void:
	var chat_text = chat_input.text
	_history.push_front(chat_text)
	if _history.size() > max_chat_history:
		_history.pop_back()

	# Detect internal mode switches.
	if chat_text.begins_with("/s "):
		_switch_chat_mode(0)
		chat_text = chat_text.substr(3)
	elif chat_text.begins_with("/p "):
		_switch_chat_mode(1)
		chat_text = chat_text.substr(3)
	elif chat_text.begins_with("/g "):
		_switch_chat_mode(2)
		chat_text = chat_text.substr(3)
	elif chat_text == "/w" or chat_text.begins_with("/w "):
		var address: PackedStringArray = _whisper_address.Split(chat_text.substr(2))
		var target := address[0]
		if target == "":
			error_line(tr("CHAT_WHISPER_USAGE"))
			_clear_input()
			return
		_whisper_to(target)
		chat_text = address[1]
	elif chat_text == "/r" or chat_text.begins_with("/r "):
		if _last_whisperer == "":
			error_line(tr("CHAT_REPLY_NOBODY"))
			_clear_input()
			return
		_whisper_to(_last_whisperer)
		chat_text = chat_text.substr(2).strip_edges()

	# Special case handling for internal commands.
	if chat_text == "":
		# A prefix alone, "/w Bob" say, only chose where the next lines go.
		pass
	elif chat_text == "/clear":
		_handle_clear_chat()
	elif _refuses_emote(chat_text):
		pass
	elif chat_text.begins_with("/"):
		# Mode 7 is the command type as this is a command for the server. The text with any mode prefix taken
		# off, so "/p /help" asks for help rather than for a command called "/p".
		_send_chat(chat_text, 7)
	else:
		# Regular send to the server
		_say(chat_text)

	_clear_input()


## Says [param text] in the chosen mode: to everybody near, the party, the guild, or the one master whispered to.
func _say(text: String) -> void:
	var whisper_target := ""
	if chat_mode_option.selected == _WHISPER_MODE_INDEX:
		whisper_target = user_whisper_input.text.strip_edges()
		if whisper_target == "":
			error_line(tr("CHAT_WHISPER_NO_TARGET"))
			return

	_send_chat(text, BNET_MODE_MAP[chat_mode_option.selected], whisper_target)


func _send_chat(text: String, mode: int, target_player: String = "") -> void:
	var msg := ChatCMSG.new()
	msg.Text = text
	msg.ChatMode = mode
	if target_player != "":
		msg.TargetPlayerName = target_player
	ConnectionManager.send(msg)


## An emote the body the player controls has no clips for - a bestia asked to cheer - is answered here rather than
## sent: the server would play it, and nobody would see anything. Every other emote is an ordinary command.
func _refuses_emote(chat_text: String) -> bool:
	var emote := EmoteDB.get_instance().from_command(chat_text)
	if emote == null or EmoteDB.controlled_can_play(emote):
		return false
	error_line(tr("EMOTE_BODY_CANNOT") % [tr(emote.label_key)])
	return true


func _clear_input() -> void:
	chat_input.text = ""
	chat_input.release_focus()
	_history_index = -1


func _handle_clear_chat() -> void:
	for n in lines_container.get_children():
		n.queue_free()


func _switch_chat_mode(modeIdx: int) -> void:
	chat_mode_option.select(modeIdx)
	chat_mode_option.show()
	_show_name_field_for(modeIdx)


## Whisper mode stays on [param target], so the next plain lines go to the same master.
func _whisper_to(target: String) -> void:
	_switch_chat_mode(_WHISPER_MODE_INDEX)
	user_whisper_input.text = target


## Only a whisper names somebody, so only whisper mode shows the name field.
func _show_name_field_for(mode_idx: int) -> void:
	user_whisper_input.visible = mode_idx == _WHISPER_MODE_INDEX


## A neutral notice, in yellow.
##
## Public because the refusals handled in [method _on_operation_error] are not the only things with nowhere
## else to be said - the map has no text of its own either, and a map that has stopped working has to be able
## to say so.
##
## The colour is fixed rather than a parameter: which of the two a message is belongs to the message, and a
## caller free to pass any colour is a caller free to make a denial look like a notice.
func system_line(text: String) -> void:
	_add_chat_line(text, _SYSTEM_COLOR)


## Something the player asked for and did not get, in red.
func error_line(text: String) -> void:
	_add_chat_line(text, _ERROR_COLOR)


## The player came into possession of something. The item is named in its own colour and answers to a hover.
##
## Takes the item rather than a finished line for the reason the colour is not a parameter either: the item
## lines are the only ones rendered as markup, and a caller free to pass markup is free to pass anything.
func obtained_line(item: ItemResource, amount: int) -> void:
	# The count is inside the link as well as the name. At chat font size a bare item name is a small thing
	# to have to hit with the cursor.
	_add_item_line(tr("CHAT_ITEM_OBTAINED"), item, tr("ITEM_OBTAINED_AMOUNT") % [amount, tr(item.name_key)])


## A piece of gear went onto the entity the player drives, named and hoverable like an obtained item.
func equipped_line(item: ItemResource, upgrade_level: int) -> void:
	_add_item_line(tr("CHAT_ITEM_EQUIPPED"), item, _gear_name(item, upgrade_level))


## A piece of gear came off the entity the player drives - taken off by the player, or stripped by a skill.
func unequipped_line(item: ItemResource, upgrade_level: int) -> void:
	_add_item_line(tr("CHAT_ITEM_UNEQUIPPED"), item, _gear_name(item, upgrade_level))


## The name the item's details give it, upgrade and all, so the line says which of two swords it was.
func _gear_name(item: ItemResource, upgrade_level: int) -> String:
	var named := tr(item.name_key)
	if upgrade_level > 0:
		named += " +%d" % upgrade_level

	return named


## Writes [param template] with [param named] filled in as a link to [param item].
func _add_item_line(template: String, item: ItemResource, named: String) -> void:
	var link := "[url=%d][color=#%s]%s[/color][/url]" % [item.item_id, _ITEM_COLOR.to_html(false), named]

	var line := _add_rich_chat_line(template % link)
	line.meta_hover_started.connect(_begin_item_hover.bind(line))
	line.meta_hover_ended.connect(func(_meta: Variant) -> void: _end_item_hover(line))
	line.tree_exiting.connect(func() -> void: _end_item_hover(line))


func _begin_item_hover(meta: Variant, line: RichTextLabel) -> void:
	# An item can leave the catalogue between a line being written and that line being hovered.
	var item := ItemDB.get_instance().get_item(int(meta))
	if item == null:
		return

	_hovered_line = line
	item_hovered.emit(item)


## Ends the hover only for the line that owns it, so a line trimmed off the top does not put out the details
## the player is reading about a different one.
func _end_item_hover(line: RichTextLabel) -> void:
	if _hovered_line != line:
		return

	_hovered_line = null
	item_hover_ended.emit()


## Adds a new chat line in any colour.
##
## Private: callers outside pick a *kind* of line - [method system_line] or [method error_line] - and the
## colour follows from that, so the palette stays in one place.
func _add_chat_line(text: String, color: Color = Color.WHITE) -> Label:
	var new_line := Label.new()
	new_line.text = text
	new_line.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	new_line.theme_type_variation = &"ChatLine"
	if color != Color.WHITE:
		new_line.add_theme_color_override("font_color", color)

	_append_line(new_line)
	return new_line


## A line that carries markup, for the item lines - the only kind this window writes itself.
##
## Deliberately not offered to callers outside, and deliberately not what [method _add_chat_line] became:
## every other line holds text a player or the server typed, and with BBCode enabled markup in that is markup
## they wrote - a [code][img][/code] in a public message would draw on everyone else's screen.
func _add_rich_chat_line(bbcode: String) -> RichTextLabel:
	var new_line := RichTextLabel.new()
	new_line.bbcode_enabled = true
	new_line.theme_type_variation = &"ChatRichLine"
	# Without both of these a RichTextLabel scrolls its own text inside a fixed height instead of growing to
	# fit the line, which in this container means a one-line-tall window.
	new_line.fit_content = true
	new_line.scroll_active = false
	new_line.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	# An underlined meta reads as a web link rather than as a thing in the world.
	new_line.meta_underlined = false
	new_line.text = bbcode

	_append_line(new_line)

	return new_line


## Hangs a line at the bottom, keeps the window inside [member max_chat_lines], and keeps a chat that was
## scrolled to the bottom at the bottom.
func _append_line(line: Control) -> void:
	var was_at_bottom = scroll_container.scroll_vertical >= scroll_container.get_v_scroll_bar().max_value - scroll_container.get_v_scroll_bar().page

	line.layout_mode = 2
	lines_container.add_child(line)

	while lines_container.get_child_count() > max_chat_lines:
		var oldest_line = lines_container.get_child(0)
		lines_container.remove_child(oldest_line)
		oldest_line.queue_free()

	if was_at_bottom:
		# Deferred so the scroll runs after the layout has taken the new line into account.
		call_deferred("_scroll_to_bottom")


func _scroll_to_bottom() -> void:
	# Wait for the next frame to ensure layout is updated
	await get_tree().process_frame
	scroll_container.scroll_vertical = int(scroll_container.get_v_scroll_bar().max_value)


## Reports an operation error as a chat refusal, and ignores every one this window has no wording for -
## which is every operation error except the chat, equip, chart and trade refusals: whichever window raised
## those handles them itself.
##
## The chat window is the client's only system-message channel, and for a chat refusal it is also the right
## one: a player whose message went nowhere has to be told in the window they typed it in, since a toast
## somewhere else would leave them retyping. The equip and chart refusals are here for want of anywhere
## better - neither the equipment window nor the map shows text at all - and move the day either grows a
## status line of its own.
##
## The translation key is built straight from [code]OperationError.CodeName[/code] - matching on the name
## rather than the ordinal is what keeps a new denial reason from being re-declared here as a bare number -
## so a new chat refusal needs only a [code]general.csv[/code] row, no entry in this file at all.
## [method Object.tr] echoes a missing key straight back, which is how a code with no row here - because it
## belongs to another window - is told apart from one this window actually owns.
##
## That silent return is load-bearing, and it cuts both ways: it is also what hid the whole table going dead
## when [code]CodeName[/code] lost its underscores, since a wrong key is indistinguishable from a key another
## window owns. Nothing at runtime can tell those apart, so the guard against it is [code]EnumNameTest[/code]
## in [code]tests/BestiaClient.Tests[/code], which checks every [code]ERROR_*[/code] row against the
## [code]OpError[/code] values at build time.
func _on_operation_error(message) -> void:
	var key := "ERROR_%s" % message.CodeName.to_upper()
	var template := tr(key)
	if template == key:
		return

	# A template with placeholders and no args would render "%s" at the player, so a mismatch falls back to
	# the raw template rather than a broken sentence.
	var text := template
	if message.Args.size() > 0:
		text = template % Array(message.Args)

	error_line(text)


## The success counterpart of [method _on_operation_error]: a [code]SUCCESS_*[/code] row in general.csv makes a
## success worth a system line here, and a code without one is another window's to show.
func _on_operation_success(message) -> void:
	var key := "SUCCESS_%s" % message.CodeName.to_upper()
	var text := tr(key)
	if text != key:
		system_line(text)


## Only our own traps are worth a line; a stranger's catch is seen, not announced.
func _on_bestia_capture(message: BestiaCaptureSMSG) -> void:
	var entity_manager := EntityManager.get_instance()
	if entity_manager == null or not entity_manager.is_owned_entity_id(message.TrapperEntityId):
		return

	system_line(tr("CAPTURE_SUCCESS") if message.Success else tr("CAPTURE_FAILED"))


## The master's own journey is told as the player's, a bestia's under its name. A plain walk that got there is
## not announced: the player watched it arrive. A saved route's arrival and every failure still are.
func _on_journey_ended(message: JourneyEndedSMSG) -> void:
	var entity_manager := EntityManager.get_instance()
	if entity_manager == null:
		return
	if message.FailureName == "none" and message.Name == "":
		return

	var failure := message.FailureName.to_upper()
	var bestia_name := entity_manager.owned_name_of(message.EntityId)
	var line: String
	if bestia_name == "":
		line = tr("JOURNEY_SELF_%s" % failure)
	else:
		line = tr("JOURNEY_BESTIA_%s" % failure) % bestia_name
	if message.FailureName == "none":
		system_line(line)
	else:
		error_line(line)


func _on_readable_received(message: ReadableSMSG) -> void:
	var line := _add_chat_line("")
	TextSource.show_ref(message.Text, func(text: String):
		# An old line may have left the log before its written text arrived.
		if is_instance_valid(line):
			line.text = text
	)


func _on_announcement_received(message: AnnouncementSMSG) -> void:
	_add_chat_line(tr("CHAT_LINE_ANNOUNCEMENT") % AnnouncementText.of(message), UiStyle.ANNOUNCEMENT)


func _on_chat_received(message: ChatSMSG) -> void:
	# Tagged as well as coloured, so the mode reads without telling the colours apart.
	if message.IsParty():
		_add_chat_line(tr("CHAT_LINE_PARTY") % [message.SenderName, ChatFilter.shown(message.Text)], _PARTY_COLOR)
	elif message.IsGuild():
		_add_chat_line(tr("CHAT_LINE_GUILD") % [message.SenderName, ChatFilter.shown(message.Text)], _GUILD_COLOR)
	elif message.IsWhisper():
		_add_whisper_line(message)
	elif message.SenderName != "":
		_add_chat_line("%s: %s" % [message.SenderName, ChatFilter.shown(message.Text)])
	else:
		_add_chat_line(ChatFilter.shown(message.Text))


## The player's own copy of a whisper names who it went to; a whisper from somebody else names nobody.
func _add_whisper_line(message: ChatSMSG) -> void:
	if message.TargetName != "":
		_add_chat_line(tr("CHAT_LINE_WHISPER_TO") % [message.TargetName, ChatFilter.shown(message.Text)], _WHISPER_COLOR)
	else:
		_last_whisperer = message.SenderName
		_add_chat_line(tr("CHAT_LINE_WHISPER_FROM") % [message.SenderName, ChatFilter.shown(message.Text)], _WHISPER_COLOR)
