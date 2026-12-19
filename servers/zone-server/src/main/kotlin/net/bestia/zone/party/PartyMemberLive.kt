package net.bestia.zone.party

/** What the party window shows of a member that only the node it plays on knows. */
data class PartyMemberLive(
  val level: Int?,
  val onlineData: PartyInfoSMSG.PartyMember.OnlineData?,
)
