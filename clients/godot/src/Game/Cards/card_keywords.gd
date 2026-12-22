class_name CardKeywords

## The keywords a card shows as icons, read out of its rules text, which the engine writes from the card's data. An icon
## is [code]Game/Cards/Keywords/<keyword>.svg[/code].

const _NAMES: Array[String] = [
	"Flying", "Skyguard", "Pounce", "Overrun", "Watchful", "Eager", "Rooted", "Ambush", "Venom", "Leech", "Warded",
	"Veiled", "Unbreakable", "Daunting", "Stride", "Immune", "Pack",
]
const _ICON_PATH := "res://Game/Cards/Keywords/%s.svg"
const _OWN_BESTIAS := "Your Bestias have "

static var _printed: Dictionary[int, Array] = {}


## The keywords printed on a card, in lower case.
static func printed(rules_id: int) -> Array[String]:
	if not _printed.has(rules_id):
		var found: Array[String] = []
		for sentence in _sentences(rules_id):
			_add_named(sentence, found)
		_printed[rules_id] = found
	return _printed[rules_id]


## What [param bestia] has right now: its printed keywords and those its master's Relics and Sigils give.
static func on_field(bestia: CardFieldCard, field: Array) -> Array[String]:
	var found: Array[String] = printed(bestia.CardRulesId).duplicate()
	for other: CardFieldCard in field:
		if other.Seat != bestia.Seat:
			continue
		for sentence in _sentences(other.CardRulesId):
			if sentence.begins_with(_OWN_BESTIAS):
				_add_named(sentence.trim_prefix(_OWN_BESTIAS), found)
	return found


static func icon(keyword: String) -> Texture2D:
	return load(_ICON_PATH % keyword)


static func _sentences(rules_id: int) -> PackedStringArray:
	return str(CardCatalog.card(rules_id).get("text", "")).split(". ", false)


static func _add_named(sentence: String, found: Array[String]) -> void:
	var first_word := sentence.get_slice(" ", 0).trim_suffix(".")
	if first_word in _NAMES and not found.has(first_word.to_lower()):
		found.append(first_word.to_lower())
