class_name CardMatchResult
extends PanelContainer

## How a card match ended and what it did to the rating.

signal closed

@export var result: Label
@export var reason: Label
@export var rating: Label
@export var record: Label
@export var close_button: Button


func _ready() -> void:
	close_button.pressed.connect(closed.emit)


func show_end(end: CardMatchEndSMSG) -> void:
	result.text = tr("CARD_RESULT_" + end.Result.to_upper())
	result.add_theme_color_override("font_color", {"won": UiStyle.ONLINE, "lost": UiStyle.DANGER}.get(end.Result, UiStyle.ACCENT))
	reason.text = tr("CARD_REASON_" + end.Reason.to_upper())
	var change := "%+d" % (end.RatingAfter - end.RatingBefore)
	rating.text = tr("CARD_RESULT_RATING").format({"before": end.RatingBefore, "after": end.RatingAfter, "change": change})
	record.text = tr("CARD_RESULT_RECORD").format({"wins": end.Wins, "losses": end.Losses, "draws": end.Draws})
	show()
