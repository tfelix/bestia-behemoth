class_name TutorialProgress
extends RefCounted
## Which tutorial hints a master has closed, kept on this machine per account and master.
##
## Static rather than a node, because the master creation screen asks it too, long before the game UI exists.
##
## File layout: [code]{ "accounts": { account: { "masters": { master: { "enabled": bool, "closed": [hint ids] } },
## "slot_choices": { slot: bool } } } }[/code]. A master without [code]enabled[/code] was never asked.

const DEFAULT_SAVE_PATH := "user://tutorial.json"

## Tests point this elsewhere.
static var save_path := DEFAULT_SAVE_PATH

static var _data: Dictionary = {}
static var _loaded_from := ""


static func is_closed(account: String, master: String, hint_id: StringName) -> bool:
	return String(hint_id) in _master_entry(account, master).get("closed", [])


static func close(account: String, master: String, hint_id: StringName) -> void:
	var entry := _master_entry(account, master)
	var closed: Array = entry.get("closed", [])
	if String(hint_id) in closed:
		return
	closed.append(String(hint_id))
	entry["closed"] = closed
	_save()


static func has_choice(account: String, master: String) -> bool:
	return _master_entry(account, master).has("enabled")


static func is_enabled(account: String, master: String) -> bool:
	return _master_entry(account, master).get("enabled", false)


static func set_enabled(account: String, master: String, enabled: bool) -> void:
	_master_entry(account, master)["enabled"] = enabled
	_save()


## Whether any master of this account has made a choice or closed a hint on this machine.
static func played_before(account: String) -> bool:
	var masters: Dictionary = _account_entry(account).get("masters", {})
	return masters.values().any(func(entry: Dictionary) -> bool: return not entry.is_empty())


## The choice made on the creation screen, where the new master has no id yet. Kept by the account slot it is
## created in until [method take_slot_choice] hands it to the master that appears there.
static func choose_for_slot(account: String, slot: int, enabled: bool) -> void:
	var choices: Dictionary = _account_entry(account).get_or_add("slot_choices", {})
	choices[str(slot)] = enabled
	_save()


## The creation screen's choice for [param slot], or null. Taking it removes it.
static func take_slot_choice(account: String, slot: int) -> Variant:
	var choices: Dictionary = _account_entry(account).get("slot_choices", {})
	if not choices.has(str(slot)):
		return null
	var enabled: bool = choices[str(slot)]
	choices.erase(str(slot))
	_save()
	return enabled


## Shows every hint to this master again.
static func reset(account: String, master: String) -> void:
	_master_entry(account, master)["closed"] = []
	_save()


## The entry is created on first touch, so callers can write into it; it reaches the file on the next save.
static func _master_entry(account: String, master: String) -> Dictionary:
	var account_entry := _account_entry(account)
	var masters: Dictionary = account_entry.get_or_add("masters", {})
	return masters.get_or_add(master, {})


static func _account_entry(account: String) -> Dictionary:
	_load()
	var accounts: Dictionary = _data.get_or_add("accounts", {})
	return accounts.get_or_add(account, {})


static func _load() -> void:
	if _loaded_from == save_path:
		return
	_loaded_from = save_path
	_data = {}

	if not FileAccess.file_exists(save_path):
		return
	var file := FileAccess.open(save_path, FileAccess.READ)
	if file == null:
		push_warning("TutorialProgress: could not read %s" % save_path)
		return
	var parsed = JSON.parse_string(file.get_as_text())
	file.close()

	# A broken file costs at most some hints shown twice, so it is dropped rather than failing the launch.
	if parsed is Dictionary:
		_data = parsed


static func _save() -> void:
	var file := FileAccess.open(save_path, FileAccess.WRITE)
	if file == null:
		push_warning("TutorialProgress: could not write %s" % save_path)
		return
	file.store_string(JSON.stringify(_data, "\t"))
	file.close()
