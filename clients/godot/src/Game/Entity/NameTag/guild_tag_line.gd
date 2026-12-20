class_name GuildTagLine

## The name tag's second line for a member of a guild, as Ragnarok Online writes it: the guild, then the rank.


static func of(tag: GuildTagComponentSMSG) -> String:
	if tag == null:
		return ""
	var guild := tag.GuildName
	if not tag.HouseName.is_empty():
		guild = TranslationServer.translate("GUILD_OF_HOUSE") % [guild, tag.HouseName]
	return "%s [%s]" % [guild, tag.RankTitle]


## The emblem beside [param label]'s guild line; made on first use. @return what to keep as [param emblem]
static func show_emblem(label: Label3D, emblem: NameTagEmblem, emblem_hash: String) -> NameTagEmblem:
	if emblem == null:
		if emblem_hash.is_empty():
			return null
		emblem = NameTagEmblem.new()
		label.add_child(emblem)
	emblem.show_beside(label, emblem_hash)
	return emblem


static func under(entity_name: String, guild_line: String) -> String:
	if guild_line.is_empty():
		return entity_name
	return "%s\n%s" % [entity_name, guild_line]
