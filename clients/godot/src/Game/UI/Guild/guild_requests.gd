class_name GuildRequests

## The player's guild and its Strongholds.
##
## Static senders only: every reply arrives through [method ConnectionManager.on].


## Asks for our guild; answered with a GuildInfoSMSG, an empty one when we are in no guild.
static func request_guild_info() -> void:
	ConnectionManager.send(RequestGuildInfoCMSG.new())


## Founds a guild named [param guild_name], spending a Founder's Seal from the master's bag.
static func create_guild(guild_name: String) -> void:
	var msg = CreateGuildCMSG.new()
	msg.Name = guild_name
	ConnectionManager.send(msg)


static func invite_to_guild(master_name: String) -> void:
	var msg = InviteToGuildCMSG.new()
	msg.MasterName = master_name
	ConnectionManager.send(msg)


## Answers the prompt a GuildInvitationSMSG raised.
static func answer_guild_invite(invitation_id: int, accept: bool) -> void:
	var msg = AnswerGuildInviteCMSG.new()
	msg.InvitationId = invitation_id
	msg.Accept = accept
	ConnectionManager.send(msg)


static func leave_guild() -> void:
	ConnectionManager.send(LeaveGuildCMSG.new())


## Kicks and expels [param master_id]; it cannot be invited again until [method lift_guild_expulsion].
static func kick_guild_member(master_id: int, reason: String) -> void:
	var msg = KickGuildMemberCMSG.new()
	msg.MasterId = master_id
	msg.Reason = reason
	ConnectionManager.send(msg)


static func lift_guild_expulsion(master_id: int) -> void:
	var msg = LiftGuildExpulsionCMSG.new()
	msg.MasterId = master_id
	ConnectionManager.send(msg)


## The leader hands the guild to [param master_id] and takes that member's rank.
static func transfer_guild_leadership(master_id: int) -> void:
	var msg = TransferGuildLeadershipCMSG.new()
	msg.MasterId = master_id
	ConnectionManager.send(msg)


static func set_guild_member_rank(master_id: int, rank_id: int) -> void:
	var msg = SetGuildMemberRankCMSG.new()
	msg.MasterId = master_id
	msg.RankId = rank_id
	ConnectionManager.send(msg)


## Edits a rank, or adds one at the bottom when [param rank_id] is 0.
static func save_guild_rank(
	rank_id: int,
	rank_name: String,
	tax_percent: int,
	can_invite: bool,
	can_kick: bool,
	can_manage_ranks: bool,
	can_use_guild_skills: bool,
	can_edit_motd: bool,
	can_deposit: bool,
	can_take: bool,
) -> void:
	var msg = SaveGuildRankCMSG.new()
	msg.RankId = rank_id
	msg.Name = rank_name
	msg.TaxPercent = tax_percent
	msg.CanInvite = can_invite
	msg.CanKick = can_kick
	msg.CanManageRanks = can_manage_ranks
	msg.CanUseGuildSkills = can_use_guild_skills
	msg.CanEditMotd = can_edit_motd
	msg.CanDeposit = can_deposit
	msg.CanTake = can_take
	ConnectionManager.send(msg)


static func delete_guild_rank(rank_id: int) -> void:
	var msg = DeleteGuildRankCMSG.new()
	msg.RankId = rank_id
	ConnectionManager.send(msg)


## The leader spends a guild skill point on the guild skill [param skill_id].
static func invest_guild_skill(skill_id: int) -> void:
	var msg = InvestGuildSkillCMSG.new()
	msg.SkillId = skill_id
	ConnectionManager.send(msg)


## Replaces the guild's message of the day; both empty clears it.
static func set_guild_motd(title: String, body: String) -> void:
	var msg = SetGuildMotdCMSG.new()
	msg.Title = title
	msg.Body = body
	ConnectionManager.send(msg)


## Replaces the guild's emblem with [param png], a 32x32 PNG made by [EmblemPicture].
static func set_guild_emblem(png: PackedByteArray) -> void:
	var msg = SetGuildEmblemCMSG.new()
	msg.Png = png
	ConnectionManager.send(msg)


## Asks for the guild's newest log entries; answered with a GuildLogSMSG.
static func request_guild_log() -> void:
	ConnectionManager.send(RequestGuildLogCMSG.new())


## The guild window's Stronghold tab: [param action] is the proto's StrongholdTabAction, [param seed_rank] the
## Stronghold to collect from. Answered with a StrongholdTabSMSG.
static func stronghold_tab(action: int, seed_rank: int = 0) -> void:
	var msg = StrongholdTabCMSG.new()
	msg.Action = action
	msg.SeedRank = seed_rank
	ConnectionManager.send(msg)


## The leader ends the guild. [param confirm_name] is the name the player typed, compared by the server.
static func disband_guild(confirm_name: String) -> void:
	var msg = DisbandGuildCMSG.new()
	msg.ConfirmName = confirm_name
	ConnectionManager.send(msg)
