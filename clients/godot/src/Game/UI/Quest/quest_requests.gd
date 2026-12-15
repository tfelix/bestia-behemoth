class_name QuestRequests

## The quest log.
##
## Static senders only: every reply arrives through [method ConnectionManager.on].


## Drops an accepted quest, or clears one that ended. Answered by a QuestUpdatedSMSG.
static func abandon_quest(quest_id: int) -> void:
	var msg = AbandonQuestCMSG.new()
	msg.QuestId = quest_id
	ConnectionManager.send(msg)


## Picks one choice at the decide step of a quest. The pick is final. Answered by a QuestUpdatedSMSG.
static func decide_quest(quest_id: int, choice_id: String) -> void:
	var msg = DecideQuestCMSG.new()
	msg.QuestId = quest_id
	msg.ChoiceId = choice_id
	ConnectionManager.send(msg)
