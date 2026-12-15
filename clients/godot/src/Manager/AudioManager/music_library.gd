extends Resource
class_name MusicLibrary

## The songs the [MusicPlayer] plays, by cue. Every cue the game asks for is listed in the .tres, so a song still
## missing is an empty entry, and an empty entry plays silence.

## The menu picks at random from these.
@export var menu_tracks: Array[AudioStream] = []

## The world's songs by cue: [code]region_<region>_day[/code] and [code]_night[/code],
## [code]settlement_village[/code] / [code]_town[/code] / [code]_city[/code], [code]inn[/code],
## [code]own_stronghold[/code], [code]old_place[/code], [code]battle[/code], the looping [code]combat_layer[/code]
## and the [code]skill_learned[/code] stinger, and the intro's [code]intro_home[/code].
@export var tracks: Dictionary[StringName, AudioStream] = {}

## Which region's songs play over each biome, keyed by the worldgen biome name the chunks carry.
@export var region_of_biome: Dictionary[StringName, StringName] = {}


func track(cue: StringName) -> AudioStream:
	return tracks.get(cue)


## The region a biome's land belongs to, or [code]&""[/code] for a biome no region claims.
func region_of(biome: StringName) -> StringName:
	return region_of_biome.get(biome, &"")
