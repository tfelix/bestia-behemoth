package net.bestia.zone.blackboard

/** What a blackboard commission asks for. See "Commission Types" on the questing page of the design docs. */
enum class CommissionKind(val assigned: Boolean) {
  GATHER(assigned = false),
  TRANSPORT(assigned = true),
  BOUNTY(assigned = false),
  BODYGUARD(assigned = true),
}
