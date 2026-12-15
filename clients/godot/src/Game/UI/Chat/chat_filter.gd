class_name ChatFilter

## What other players wrote, as this player wants to read it: with bad words masked unless they turned the filter
## off. Names need no masking here, the server refuses a bad one.

static var _reader: WordFilterReader = null


static func shown(text: String) -> String:
	if not SettingsManager.get_instance().chat_filter_enabled:
		return text
	if _reader == null:
		_reader = WordFilterReader.new()
	return _reader.Mask(text)
