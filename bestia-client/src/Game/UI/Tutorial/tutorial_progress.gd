class_name TutorialProgress
extends RefCounted
## Which tutorial hints a master has closed, kept on this machine per account and master.
##
## Static rather than a node, because the master creation screen asks it too, long before the game UI exists.
##
## File layout: [code]{ "accounts": { account: { "masters": { master: { "closed": [hint ids] } } } } }[/code]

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
