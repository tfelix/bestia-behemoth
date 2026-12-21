class_name LanguageSettings

## Applies [member ClientSettings.language]: the chosen language, or the system's while none is chosen. A language
## without a translation of its own shows English, the project's fallback locale.

const FALLBACK := "en"

## Each language's name in itself, so a player who cannot read the current one still finds their own.
const NATIVE_NAMES := {
	"en": "English",
	"de": "Deutsch",
}

static var _launched := false


## For the main menu, which is shown again after every logout.
static func apply_at_launch() -> void:
	if _launched:
		return
	_launched = true
	apply()


static func apply() -> void:
	TranslationServer.set_locale(effective())


## The language the client shows: the chosen one, else the system's when there is a translation for it, else English.
static func effective() -> String:
	var chosen := SettingsManager.get_instance().language
	if available().has(chosen):
		return chosen
	var system := OS.get_locale_language()
	return system if available().has(system) else FALLBACK


## The languages that have a translation, English first.
static func available() -> PackedStringArray:
	var languages := PackedStringArray([FALLBACK])
	for locale in TranslationServer.get_loaded_locales():
		var language := locale.get_slice("_", 0)
		if not languages.has(language):
			languages.append(language)
	return languages


static func native_name(language: String) -> String:
	return NATIVE_NAMES.get(language, TranslationServer.get_language_name(language))
