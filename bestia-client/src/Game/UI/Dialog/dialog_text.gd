class_name DialogText
## Turns a [DialogContent] into displayable, localized text.
##
## The server never sends text - only a dialog id and typed placeholder values - so everything
## visible is assembled here: the sentence comes from [code]dialogs.csv[/code], and each
## [code]{placeholder}[/code] in it is filled from the args. A client-only dialog goes through the same
## path with no args at all, which is what makes local and server dialogs interchangeable to the window.
##
## This is the first place in the client that treats a translated string as a [i]template[/i].
## Everywhere else builds a hardcoded English sentence around a translated fragment (see
## [code]drop_amount_dialog.gd[/code]'s "Drop how many %s?"), which cannot be translated as a whole.
## New user-facing text should follow the pattern here instead.
##
## Note these are [i]static[/i] helpers, so they go through [TranslationServer] rather than
## [method Object.tr] - [code]tr()[/code] is an instance method and is not callable without one.


## Resolves the body text. Returns the raw translation key if it is missing from
## [code]dialogs.csv[/code], which is the default lookup behaviour and exactly what we want in
## development - a missing dialog is loud on screen rather than silently blank.
static func resolve(content: DialogContent) -> String:
	return _format(_translate(content.text_key), content.args)


## Resolves the window title, or an empty string if this dialog has no [code]_TITLE[/code] row.
## Titles are optional by design: plenty of dialogs are just a line of text.
static func resolve_title(content: DialogContent) -> String:
	if content.title_key.is_empty():
		return ""

	var translated := _translate(content.title_key)

	# The lookup echoes the key back when there is no entry for it, which is how we detect "no title".
	if translated == content.title_key:
		return ""

	return _format(translated, content.args)


## Resolves a bare key and its args, for callers that have a line rather than a [DialogContent].
##
## A conversation carries its key outright instead of a catalogue id - the key is computed from an
## event kind, and the only numeric mapping would be an enum ordinal - so it cannot build a
## [DialogContent] and comes in here instead. Same two steps either way: translate, then fill.
static func resolve_line(key: String, args: Array) -> String:
	return _format(_translate(key), args)


## Resolves a [code]TextRef[/code] from the server: its key and args, as [method resolve_line] does.
static func resolve_ref(ref) -> String:
	return resolve_line(ref.Key, Array(ref.Args))


## Fills a text written for this world with the args of its [code]TextRef[/code]. See [TextSource].
static func resolve_body(body: String, ref) -> String:
	return _format(body, Array(ref.Args))


static func _translate(key: String) -> String:
	return TranslationServer.translate(key)


static func text_key(dialog_id: int) -> String:
	return "DIALOG_%d_TEXT" % dialog_id


static func title_key(dialog_id: int) -> String:
	return "DIALOG_%d_TITLE" % dialog_id


static func _format(template: String, args: Array) -> String:
	if args.is_empty():
		return template

	var values := {}

	for arg in args:
		values[arg.Name] = _resolve_arg(arg)

	# A token may be a whole line with placeholders of its own: a hearsay frame carries the memory it
	# wraps as {tale}, together with that memory's args. One level is all any line nests.
	var filled := {}
	for name in values:
		filled[name] = values[name].format(values)

	return template.format(filled)


## Renders one placeholder value. Item and skill args deliberately arrive as ids rather than
## finished strings so their names get localized here, out of the client's own DBs, instead of
## being frozen into whatever language the server happened to use.
static func _resolve_arg(arg) -> String:
	match arg.KindName:
		"text":
			return arg.Text
		"number":
			return str(arg.Number)
		"item":
			var item := ItemDB.get_instance().get_item(int(arg.Number))
			if item == null:
				printerr("DialogText: unknown item id %d in dialog arg '%s'" % [arg.Number, arg.Name])
				return "?"
			return _translate(item.name_key)
		"species":
			var species := BestiaDB.get_instance().get_bestia(int(arg.Number))
			if species == null:
				printerr("DialogText: unknown species id %d in arg '%s'" % [arg.Number, arg.Name])
				return "?"
			return _translate(species.name_key)
		"skill":
			var attack := AttackDB.get_instance().get_attack(int(arg.Number))
			if attack == null:
				printerr("DialogText: unknown skill id %d in dialog arg '%s'" % [arg.Number, arg.Name])
				return "?"
			return attack.display_name()
		"name":
			# A proper noun out of the world generator, deliberately not translated: it is built from
			# invented stems that belong to no language, and a lookup would replace a real place name
			# with a missing key.
			return arg.Text
		"token":
			# A key in its own right. This nested lookup is what lets a sentence assembled out of
			# generated history be translated rather than shipped in English.
			return _translate(arg.Text)
		"entity":
			return _resolve_entity_name(int(arg.Number))
		_:
			printerr("DialogText: unhandled dialog arg kind '%s' for '%s'" % [arg.KindName, arg.Name])
			return "?"


## Only entities the server names individually carry one - a townsperson and a master do, a wolf is a
## species. Anything unnamed still degrades visibly rather than silently.
static func _resolve_entity_name(entity_id: int) -> String:
	var manager := EntityManager.get_instance()
	if manager == null:
		return "???"

	var entity := manager.get_entity(entity_id)
	if entity == null:
		printerr("DialogText: dialog referenced unknown entity %d" % entity_id)
		return "???"

	var display_name := entity.get_display_name()
	return display_name if not display_name.is_empty() else "???"
