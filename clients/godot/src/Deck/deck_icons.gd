class_name DeckIcons

## The Deck's buttons as characters of an icon font, so that any label can show one in the middle of its text.
##
## Texts name a button as [code]{pad:a}[/code].

const _FONT: FontFile = preload("res://Deck/steam_deck_icons.ttf")
const _TEXT_FONT: FontFile = preload("res://Theme/OpenSans-SemiBold.woff2")

## Code points from the pack's kenney_input_steam_deck_map.txt.
const _CHARACTERS: Dictionary[StringName, int] = {
	&"a": 0xE001,
	&"b": 0xE003,
	&"x": 0xE01D,
	&"y": 0xE01F,
	&"l1": 0xE007,
	&"l2": 0xE009,
	&"r1": 0xE013,
	&"r2": 0xE015,
	&"menu": 0xE00F,
	&"view": 0xE01B,
	&"dpad": 0xE021,
	&"stick_l": 0xE030,
	&"stick_r": 0xE038,
}

static var _PLACEHOLDER := RegEx.create_from_string("\\{pad:(\\w+)\\}")


## Lets the interface's font draw the icons. Once per launch, and only on a Deck.
static func install() -> void:
	if _FONT not in _TEXT_FONT.fallbacks:
		_TEXT_FONT.set_fallbacks(_TEXT_FONT.fallbacks + [_FONT])


static func of(button: StringName) -> String:
	return String.chr(_CHARACTERS[button])


## [param text] with every [code]{pad:...}[/code] replaced by its icon.
static func in_text(text: String) -> String:
	var worded := text
	for found in _PLACEHOLDER.search_all(text):
		worded = worded.replace(found.get_string(), of(StringName(found.get_string(1))))
	return worded


## The key of the Deck's own wording for a text that names the mouse, kept beside it as [code]<key>_DECK[/code].
## [param key] itself where there is none, and always off the Deck.
static func key_for(key: String) -> String:
	if not SteamDeck.is_active():
		return key
	var deck_key := key + "_DECK"
	return deck_key if String(TranslationServer.translate(deck_key)) != deck_key else key
