extends Control
## Card faces of every kind and element, with the hover preview of one, to judge the card frame.
##
## Interactive (hover a card for its preview):
##   godot --path bestia-client/src res://Dev/CardFaceHarness/CardFaceHarness.tscn
## One screenshot, then quit:
##   DISPLAY=:0 godot --path bestia-client/src --resolution 1600x900 res://Dev/CardFaceHarness/CardFaceHarness.tscn -- --out=/tmp/cards.png

## A Wellspring, a Quick, an X cost, the longest text, a Relic, a Sigil, colorless, a big Bestia, an Ultra Rare,
## two species cards and a holy card.
const _CARDS := [1, 14, 100, 107, 61, 65, 281, 22, 97, 320, 340, 210]


func _ready() -> void:
	var background := ColorRect.new()
	background.color = Color(0.07, 0.07, 0.08)
	background.set_anchors_preset(Control.PRESET_FULL_RECT)
	add_child(background)

	var grid := GridContainer.new()
	grid.columns = 6
	grid.position = Vector2(16, 16)
	grid.add_theme_constant_override("h_separation", 10)
	grid.add_theme_constant_override("v_separation", 10)
	add_child(grid)
	for rules_id in _CARDS:
		var face := CardFace.new()
		face.rules_id = rules_id
		face.preview_on_hover = true
		grid.add_child(face)

	var out := _arg("out")
	if out != "":
		await get_tree().create_timer(1.0).timeout
		# A screenshot has no mouse, so the longest text shows its preview as a hover would.
		grid.get_child(_CARDS.find(107)).mouse_entered.emit()
		await get_tree().process_frame
		await get_tree().process_frame
		get_viewport().get_texture().get_image().save_png(out)
		print("[card-face-harness] wrote ", out)
		get_tree().quit()


func _arg(key: String) -> String:
	for arg in OS.get_cmdline_user_args():
		if arg.begins_with("--%s=" % key):
			return arg.substr(key.length() + 3)
	return ""
