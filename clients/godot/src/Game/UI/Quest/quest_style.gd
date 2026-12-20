class_name QuestStyle
## How every quest window words and colours a quest: the board, the log and the tracker show it the same way.
##
## Static helpers, so they go through [TranslationServer] rather than [method Object.tr].

## By the band [QuestFormatter] rates a quest's suggested level in, as players know it from other games.
const BAND_COLOURS := {
	"trivial": Color(0.60, 0.60, 0.62),
	"easy": Color(0.45, 0.85, 0.45),
	"fair": Color(1.0, 0.82, 0.35),
	"hard": Color(1.0, 0.55, 0.25),
	"deadly": Color(0.90, 0.38, 0.38),
}

const ENDED_STATUSES := ["completed", "expired", "withdrawn", "superseded", "failed"]

static var _formatter := QuestFormatter.new()


static func title_of(quest) -> String:
	var title := DialogText.resolve_ref(quest.Title)
	# The master's bestia works it, and the log says which one.
	if not quest.WorkerName.is_empty():
		title += " (%s)" % quest.WorkerName
	return title


## The longer text under the title: the title key's [code]_TEXT[/code] twin, with the poster and the pay added to
## the quest's own args. Empty when the twin has no row.
static func text_of(quest) -> String:
	var key: String = quest.Title.Key.replace("_TITLE", "_TEXT")
	if TranslationServer.translate(key) == key:
		return ""

	# Untyped, so plain dictionaries can join the quest's typed args: DialogText reads both the same way.
	var args: Array = []
	args.append_array(quest.Title.Args)
	args.append({"Name": "poster", "KindName": "name", "Text": quest.PosterName})
	args.append({"Name": "pay", "KindName": "number", "Number": coins_of(quest)})
	return DialogText.resolve_line(key, args)


## The coins a quest pays, per unit or once: what a quest text calls its pay.
static func coins_of(quest) -> int:
	for reward in quest.Rewards:
		if reward.KindName == "coins_per_unit" or reward.KindName == "coins":
			return reward.Amount
	return 0


## Every reward of the quest in one line, such as "40 gold each, 120 EXP".
static func rewards_of(quest) -> String:
	var parts: PackedStringArray = []
	for reward in quest.Rewards:
		parts.append(_reward_text(reward))
	return ", ".join(parts)


static func _reward_text(reward) -> String:
	match reward.KindName:
		"coins_per_unit":
			return TranslationServer.translate("QUEST_REWARD_COINS_EACH") % reward.Amount
		"coins":
			return TranslationServer.translate("QUEST_REWARD_COINS") % reward.Amount
		"exp":
			return TranslationServer.translate("QUEST_REWARD_EXP") % reward.Amount
		"item":
			var item := ItemDB.get_instance().get_item(reward.ItemId)
			var item_name: String = String(TranslationServer.translate(item.name_key)) if item != null else "?"
			return TranslationServer.translate("QUEST_REWARD_ITEM") % [reward.Amount, item_name]
	return ""


## How long the master of an assigned quest has, such as "6 h".
static func job_time(quest) -> String:
	var minutes: int = quest.JobMinutes
	if minutes >= 24 * 60:
		@warning_ignore("integer_division")
		return TranslationServer.translate("QUEST_TIME_LEFT_DAYS") % (minutes / (24 * 60))
	if minutes >= 60:
		@warning_ignore("integer_division")
		return TranslationServer.translate("QUEST_TIME_LEFT_HOURS") % (minutes / 60)
	return TranslationServer.translate("QUEST_TIME_LEFT_MINUTES") % minutes


## Drops [param quest] from the log. Giving up a running assigned quest costs its stake, so that asks first.
static func drop(owner: Node, quest) -> void:
	if not (quest.Assigned and quest.RoleName == "accepted" and not has_ended(quest)):
		QuestRequests.abandon_quest(quest.QuestId)
		return

	var dialog := ConfirmationDialog.new()
	dialog.dialog_text = TranslationServer.translate("QUEST_DROP_ASSIGNED_CONFIRM") % quest.Stake
	dialog.confirmed.connect(func() -> void: QuestRequests.abandon_quest(quest.QuestId))
	dialog.visibility_changed.connect(func() -> void:
		if not dialog.visible:
			dialog.queue_free()
	)
	owner.add_child(dialog)
	dialog.popup_centered()


static func time_left(quest) -> String:
	var now := int(Time.get_unix_time_from_system() * 1000.0)
	var unit := _formatter.TimeLeftUnit(quest.DeadlineEpochMs, now)
	if unit == "ended":
		return TranslationServer.translate("QUEST_TIME_LEFT_ENDED")
	return TranslationServer.translate("QUEST_TIME_LEFT_%s" % unit.to_upper()) % _formatter.TimeLeftAmount(quest.DeadlineEpochMs, now)


static func level_colour(suggested_level: int) -> Color:
	var manager := EntityManager.get_instance()
	var master := manager.get_master_entity() if manager != null else null
	var own_level := master.get_level() if master != null else suggested_level
	return BAND_COLOURS[_formatter.LevelBand(suggested_level, own_level)]


static func has_ended(quest) -> bool:
	return quest.StatusName in ENDED_STATUSES


static func board_fee(pay: int, percent: int) -> int:
	return _formatter.BoardFee(pay, percent)
