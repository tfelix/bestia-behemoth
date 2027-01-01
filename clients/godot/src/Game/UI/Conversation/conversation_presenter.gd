extends Node

## Turns a conversation from the server into a dialog on screen, and a clicked option into an answer.
##
## Everything visible belongs to [MessageDialog]; this only decides *what* to show and what a choice
## means. That split is the reason a conversation needed no second window: a conversation step is a
## [DialogContent] whose options are non-empty, and the queue, the presenter slot and the text
## resolution are the ones dialogs have always used.
##
## Replaced the chat-window stub this shipped behind. Nothing about the server changed for it - an
## option id is a topic id, the server keeps no conversation state, and a stale click resolves to
## whatever it would have resolved to anyway.
##
## A node in [code]UI.tscn[/code]: the server only ever sends a conversation in answer to the player talking to
## someone, so there is always a world, and [code]dialog_manager.gd[/code] buffers the rest.

## How far the player may walk from the speaker before the conversation is over. Must match the server's
## ListeningSystem, which lets the speaker go at this distance.
const _EARSHOT_METRES := 12.0

## For the intro, whose lines belong to the story: they wait for the player one after the other, however far away
## the speaker is, and cannot be cut short.
@export var is_staged := false

## Who the current conversation is with, so a chosen option can be sent back to them.
var _speaker_entity_id: int = 0

## What the speaker said last, until the player answers or closes it.
var _content: DialogContent = null


func _ready() -> void:
	set_process(false)
	ConnectionManager.on(ConversationSMSG).connect(_on_conversation_received)


## Keeps the speaker looking at the player, and ends the conversation when one of the two is gone.
func _process(_delta: float) -> void:
	var entity_manager := EntityManager.get_instance()
	var player: Entity = entity_manager.get_controlled_entity() if entity_manager != null else null
	var speaker: Entity = entity_manager.get_entity(_speaker_entity_id) if entity_manager != null else null

	if player == null or speaker == null or not _is_in_earshot(player, speaker):
		DialogManager.withdraw(_content)
		_end()
		return

	speaker.face_position(player.get_logical_position())


func _on_conversation_received(message) -> void:
	var content := DialogContent.of_conversation(message, _answer)
	if not is_staged:
		_follow(message.SpeakerEntityId, content)

	_speaker_entity_id = message.SpeakerEntityId
	DialogManager.show_content(content)


## Makes [param content] the one thing being said, in place of whatever was said before.
func _follow(speaker_entity_id: int, content: DialogContent) -> void:
	if _content != null:
		DialogManager.withdraw(_content)
	if _speaker_entity_id != 0 and _speaker_entity_id != speaker_entity_id:
		WorldRequests.end_conversation(_speaker_entity_id)

	content.can_leave = true
	content.on_dismissed = _end
	_content = content
	set_process(true)


## Sends the player's choice. Bound into each button by [MessageDialog], which knows the topic id but
## not who is being talked to.
func _answer(topic_id: int) -> void:
	if _speaker_entity_id == 0:
		return

	_content = null
	set_process(false)
	WorldRequests.answer_conversation(_speaker_entity_id, topic_id)


func _end() -> void:
	WorldRequests.end_conversation(_speaker_entity_id)
	_speaker_entity_id = 0
	_content = null
	set_process(false)


## Across the ground only, as the server measures it.
func _is_in_earshot(player: Entity, speaker: Entity) -> bool:
	var apart := player.get_logical_position() - speaker.get_logical_position()
	return Vector2(apart.x, apart.z).length() <= _EARSHOT_METRES
