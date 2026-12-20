extends Resource
class_name StatusEffectResource

## The client side of one status effect from the server's status_effects.yml: what the buff list draws for it.

## The server's effect id, as StatusEffectEntry.effect_id carries it.
@export var effect_id: int
## The server's identifier ("BLESSING"), for finding the file; the client never matches on it.
@export var identifier: String
## The server's polarity. Colours the icon's frame; the client only learns BUFF or DEBUFF from the server, never
## NEUTRAL, so it is kept here.
@export_enum("BUFF", "DEBUFF", "NEUTRAL") var polarity: String = "BUFF"
@export var icon: Texture2D
