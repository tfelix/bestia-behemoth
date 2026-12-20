class_name Notice
extends RefCounted
## One notice on its way to the screen, as [Notices] raised it. A popup's caller listens to [signal answered].

## Fires once, when the player closes a popup: true for the confirm button, false for the secondary one.
@warning_ignore("unused_signal")
signal answered(accepted: bool)

var kind: Notices.Kind
var title: String
var text: String
var is_popup := false
var confirm_label := "OK"
## Empty: the popup has only the confirm button.
var secondary_label := ""


func _init(notice_kind: Notices.Kind, notice_title: String, notice_text: String) -> void:
	kind = notice_kind
	title = notice_title
	text = notice_text
