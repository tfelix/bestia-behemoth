class_name OwnedSlots
## What the party panel and the map agree on about the player's own entities: one colour per slot, so a row
## and a dot on the map read as the same creature.
##
## Slot 0 is the master, slot n the n-th bestia in the order [method EntityManager.get_owned_entity_ids] lists.

## The colours are [GamePalette]'s owned-slot group.
static var MASTER_COLOR: Color = GamePalette.current().master_slot
static var EMPTY_COLOR: Color = GamePalette.current().empty_slot
static var _BESTIA_COLORS: Array[Color] = GamePalette.current().bestia_slots


static func color_of(slot: int) -> Color:
	if slot == 0:
		return MASTER_COLOR

	return _BESTIA_COLORS[(slot - 1) % _BESTIA_COLORS.size()]


## Draws [param button]'s icon in a slot colour in every state but disabled, leaving its frame the theme's.
static func tint_icon(button: Button, color: Color) -> void:
	for state in ["icon_normal_color", "icon_hover_color", "icon_pressed_color", "icon_hover_pressed_color", "icon_focus_color"]:
		button.add_theme_color_override(state, color)


## A bestia the player has not named goes by its species.
static func name_of(bestia: BestiaInfo) -> String:
	if bestia.Name != "":
		return bestia.Name

	var species := BestiaDB.get_instance().get_bestia(bestia.MobId)
	return str(TranslationServer.translate(species.name_key)) if species != null else "?"


## [method name_of] with the bestia's sex mark, which matters for breeding.
static func title_of(bestia: BestiaInfo) -> String:
	return ("%s %s" % [name_of(bestia), BreedingText.sex_mark(bestia.Sex)]).strip_edges()
