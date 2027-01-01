extends HBoxContainer
class_name MessageDialog
## Shows one queued dialog: who speaks, a block of localized text, and a button to read on or the answers to
## choose from. A parchment box low in the middle of the screen, with the speaker's face in a small box beside it.
##
## Server-pushed and client-only dialogs are indistinguishable from here, which is the point of
## [DialogContent] - both arrive as a pair of translation keys plus any placeholder values.
##
## Registers itself with the [code]DialogManager[/code] autoload, which owns the queue and decides
## what to show when - so this node only ever deals with the dialog currently on screen. That split
## is what lets a dialog arriving during scene loading survive until there is something to show it
## in.
##
## Both one-shot dialogs and conversations come through here. A conversation is a dialog whose
## [member DialogContent.options] is non-empty: the options become buttons and the continue button goes away,
## because a conversation is answered by choosing rather than by dismissing.
##
## Not a modal window: the rest of the screen stays usable while it is open, the bug report button above all.

## The player read on or closed the dialog.
signal confirmed()

const _DEFAULT_TITLE_KEY := "DIALOG_DEFAULT_TITLE"
const _INK := Color(0.24, 0.17, 0.10)
const _EDGE := Color(0.78, 0.58, 0.24)
const _SPEAKER := Color(0.45, 0.27, 0.10)
const _CHOICE := Color(0.87, 0.72, 0.48)
const _BUTTON_LINE := Color(0.55, 0.36, 0.14)

## How far above the bottom edge the box sits. The game's shortcut bar takes the bottom of the screen; the intro
## has none.
@export var bottom_margin := 146.0

@onready var _portrait_frame: PanelContainer = %PortraitFrame
@onready var _portrait: TextureRect = %Portrait
@onready var _self_portrait = %SelfPortrait
@onready var _speaker: Label = %Speaker
## BBCode, so dialog text can use the same markup as skill descriptions (see skills.csv).
@onready var _body: RichTextLabel = %Body
## Buttons for a conversation's options, rebuilt per dialog. Empty for everything else.
@onready var _choices: VBoxContainer = %Choices
@onready var _continue: Button = %Continue
@onready var _close: Button = %Close

var _current = null


func _ready() -> void:
	hide()
	add_to_group("world_blocking_ui")
	offset_top = -bottom_margin
	offset_bottom = -bottom_margin

	_speaker.add_theme_color_override("font_color", _SPEAKER)
	_body.add_theme_color_override("default_color", _INK)
	_style_button(_continue, _EDGE)
	_continue.text = tr("DIALOG_CONTINUE")
	_continue.pressed.connect(confirmed.emit)
	_style_button(_close, _CHOICE)
	_close.pressed.connect(confirmed.emit)
	confirmed.connect(_on_confirmed)

	ConnectionManager.on(EntitySMSG).connect(_on_entity_received)
	DialogManager.register_presenter(self)


func _exit_tree() -> void:
	DialogManager.unregister_presenter(self)


## Enter reads on, Escape closes; neither while a text field has the keyboard, such as the chat's.
func _unhandled_key_input(event: InputEvent) -> void:
	if not visible or not event.is_pressed() or event.is_echo():
		return

	if event.is_action("ui_cancel") or (event.is_action("ui_accept") and _continue.visible):
		get_viewport().set_input_as_handled()
		confirmed.emit()


## Called by DialogManager. Never call this directly - going through the manager is what keeps
## dialogs from overwriting each other.
func show_dialog(content: DialogContent) -> void:
	_current = content

	_body.text = DialogText.resolve(content)
	if content.body_ref != null:
		TextSource.show_ref(content.body_ref, func(text: String):
			# A written text may arrive after the player moved on to the next line.
			if _current == content:
				_body.text = text
		)

	_build_choices(content)
	_close.visible = content.can_leave and not content.options.is_empty()
	var is_self := _is_own_master(content.speaker_entity_id)
	_show_speaker(content)
	# Our own face says who thinks this; the name over it would only say it again.
	_speaker.visible = not is_self
	_show_portrait(content.speaker_entity_id, is_self)

	show()


func _style_button(button: Button, colour: Color) -> void:
	button.add_theme_stylebox_override("normal", UiStyle.framed(colour, _BUTTON_LINE))
	button.add_theme_stylebox_override("hover", UiStyle.framed(colour.lightened(0.15), _BUTTON_LINE))
	button.add_theme_stylebox_override("pressed", UiStyle.framed(colour.darkened(0.15), _BUTTON_LINE))
	button.add_theme_stylebox_override("focus", StyleBoxEmpty.new())
	for state in ["font_color", "font_hover_color", "font_pressed_color"]:
		button.add_theme_color_override(state, _INK)


## Replaces the option buttons, and hides the continue button when there are any.
##
## Freed rather than reused: an option list is short and rebuilt at most once per click, and pooling
## buttons would mean remembering which are still bound to a topic nobody is offering any more.
func _build_choices(content: DialogContent) -> void:
	for child in _choices.get_children():
		child.queue_free()

	_continue.visible = content.options.is_empty()

	for option in content.options:
		var button := Button.new()
		button.text = DialogText.resolve_ref(option.Line)
		button.alignment = HORIZONTAL_ALIGNMENT_LEFT
		button.focus_mode = Control.FOCUS_NONE
		_style_button(button, _CHOICE)
		button.pressed.connect(_on_option_pressed.bind(option.TopicId))
		_choices.add_child(button)


## A speaker's name wins over a title key, and both over the default.
##
## The name is already text rather than a key - it is invented by the generator and belongs to no
## language - so it is never put through [method Object.tr].
func _show_speaker(content: DialogContent) -> void:
	var speaker := content.title_override
	if speaker.is_empty():
		var dialog_title := DialogText.resolve_title(content)
		speaker = dialog_title if not dialog_title.is_empty() else tr(_DEFAULT_TITLE_KEY)

	_speaker.text = speaker


## The player's own master thinking aloud shows its own face; anyone else shows the portrait their visual was given,
## and the box goes away for whoever has none.
func _show_portrait(speaker_entity_id: int, is_self: bool) -> void:
	var entity_manager := EntityManager.get_instance()
	var picture: Texture2D = null
	if not is_self and entity_manager != null and speaker_entity_id != 0:
		var speaker: Entity = entity_manager.get_entity(speaker_entity_id)
		var visual: Visual = speaker.get_visual() if speaker != null else null
		picture = visual.dialog_portrait if visual != null else null

	_self_portrait.visible = is_self
	if is_self:
		_self_portrait.show_master()
	_portrait.texture = picture
	_portrait.visible = picture != null
	_portrait_frame.visible = is_self or picture != null


func _is_own_master(entity_id: int) -> bool:
	var entity_manager := EntityManager.get_instance()
	return entity_manager != null and entity_id != 0 and entity_id == entity_manager.get_owned_master_entity_id()


## Keeps the self portrait dressed as the master is, as the profile portrait is kept.
func _on_entity_received(msg: EntitySMSG) -> void:
	if not _is_own_master(msg.EntityId):
		return
	if msg is MasterVisualComponentSMSG:
		_self_portrait.apply_visual(msg)
	elif msg is WornGearComponentSMSG:
		_self_portrait.apply_worn_gear(msg)


## Called by DialogManager when [param content] no longer holds. Does nothing when another dialog is on screen.
func withdraw(content: DialogContent) -> void:
	if _current != content:
		return

	hide()
	_on_closed()


func _on_confirmed() -> void:
	var content := _current as DialogContent
	hide()
	_on_closed()

	if content != null and content.on_dismissed.is_valid():
		content.on_dismissed.call()


## Answers the conversation and closes, in that order.
##
## Closing first would clear [member _current] and with it the callable this needs. The reply arrives as
## a fresh dialog and queues behind this one closing, which is what keeps a conversation one window deep
## rather than a stack of them.
func _on_option_pressed(topic_id: int) -> void:
	var content := _current as DialogContent
	if content == null:
		return

	if content.on_choice.is_valid():
		content.on_choice.call(topic_id)

	hide()
	_on_closed()


## Stays idempotent: a double call would otherwise pop (and silently skip) the next queued dialog.
func _on_closed() -> void:
	if _current == null:
		return

	_current = null
	DialogManager.on_closed()
