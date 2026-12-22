extends Control
## Opens a booster of random cards without a server, again and again. Its last card is Ultra Rare in every second
## pack.
##
## Interactive (click through it as in the game):
##   godot --path clients/godot/src res://Dev/BoosterOpeningHarness/BoosterOpeningHarness.tscn
## A screenshot of every stage, then quit:
##   godot --path clients/godot/src --resolution 1780x1100 res://Dev/BoosterOpeningHarness/BoosterOpeningHarness.tscn -- --out=/tmp/booster

const _SLOTS := {"COMMON": 6, "UNCOMMON": 2}

var _packs := 0

@onready var _opening: BoosterOpening = $BoosterOpening


func _ready() -> void:
	_opening.closed.connect(func(_gains: Array) -> void: _open.call_deferred())
	var out := _arg("out")
	if out == "":
		_open()
	else:
		await _record(out)
		get_tree().quit()


func _open() -> void:
	_packs += 1
	var pack := _random_pack()
	_opening._awaited_until_msec = Time.get_ticks_msec() + 1000
	_opening.claim(pack)


func _random_pack() -> Array:
	var by_rarity := {}
	for item: ItemResource in ItemDB.get_instance().all_items():
		if item.card_rules_id != 0 and item.card_species == "":
			by_rarity.get_or_add(item.card_rarity, []).append(item)

	var amounts := {}
	for rarity: String in _SLOTS:
		for i in _SLOTS[rarity]:
			var item: ItemResource = by_rarity[rarity].pick_random()
			amounts[item] = amounts.get(item, 0) + 1
	amounts[by_rarity["RARE" if _packs % 2 == 1 else "ULTRA_RARE"].pick_random()] = 1
	return amounts.keys().map(func(item: ItemResource) -> Dictionary: return {"item": item, "amount": amounts[item]})


func _record(out: String) -> void:
	seed(7)
	_open()
	for moment: float in [0.75, 1.35, 1.75, 2.0, 2.5]:
		await _shoot_at(moment, "%s_pack_%d.png" % [out, moment * 100])
	await _until(func() -> bool: return _opening._stage == BoosterOpening.Stage.DEALT)
	await _wait(0.8)
	await _shoot("%s_dealt.png" % out)

	_opening._go_on()
	await _wait(0.17)
	await _shoot("%s_turning.png" % out)
	for i in 7:
		_opening._go_on()
		await _wait(0.05)
	await _wait(1.0)
	await _spotlight(out, "rare")
	await _wait(1.0)
	await _shoot("%s_done.png" % out)

	_opening.close()
	await _until(func() -> bool: return _opening._stage == BoosterOpening.Stage.DEALT)
	_opening._reveal(_opening._cards.back())
	await _spotlight(out, "ultra", false)
	_opening._turn_all_over()
	await _wait(0.5)
	await _shoot("%s_all.png" % out)


func _spotlight(out: String, card_name: String, start := true) -> void:
	if start:
		_opening._go_on()
	await _wait(1.2)
	await _shoot("%s_%s_charge.png" % [out, card_name])
	await _wait(0.7)
	await _shoot("%s_%s_flash.png" % [out, card_name])
	await _wait(1.2)
	await _shoot("%s_%s_lit.png" % [out, card_name])
	_opening._go_on()
	await _wait(0.6)


var _opened_at := -1.0


func _shoot_at(seconds: float, path: String) -> void:
	if _opened_at < 0.0:
		_opened_at = Time.get_ticks_msec() / 1000.0
	await _until(func() -> bool: return Time.get_ticks_msec() / 1000.0 - _opened_at >= seconds)
	await _shoot(path)


func _shoot(path: String) -> void:
	await RenderingServer.frame_post_draw
	get_viewport().get_texture().get_image().save_png(path)


func _wait(seconds: float) -> void:
	await get_tree().create_timer(seconds).timeout


func _until(done: Callable) -> void:
	while not done.call():
		await get_tree().process_frame


func _arg(key: String) -> String:
	for arg in OS.get_cmdline_user_args():
		if arg.begins_with("--%s=" % key):
			return arg.substr(key.length() + 3)
	return ""
