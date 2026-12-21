class_name CreditEntry
extends PanelContainer
## One attribution from CREDITS.txt as a card. Its layout lives in CreditEntry.tscn.

@onready var _title: Label = %Title
@onready var _author: Label = %Author
@onready var _license: Label = %License
@onready var _source: LinkButton = %Source


## [param fields] holds the entry's TASL lines by key: Title, Author, Source, License.
func show_fields(fields: Dictionary) -> void:
	_title.text = fields.get("Title", "")
	_author.text = tr("CREDITS_BY") % fields.get("Author", "") if fields.has("Author") else ""
	_author.visible = fields.has("Author")
	_license.text = fields.get("License", "")
	var source: String = fields.get("Source", "")
	_source.visible = not source.is_empty()
	_source.uri = source
	_source.tooltip_text = source
