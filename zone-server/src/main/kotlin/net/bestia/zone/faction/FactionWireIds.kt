package net.bestia.zone.faction

import net.bestia.bnet.proto.FactionBadgeComponentSMSGProto.FactionId
import net.bestia.worldgen.core.Faction

/** The Order as the client knows it; no Order is [FactionId.FACTION_NONE]. */
fun Faction?.toWireId(): FactionId {
  return when (this) {
    null -> FactionId.FACTION_NONE
    Faction.CHAOS -> FactionId.FACTION_CHAOS
    Faction.ETERNITY -> FactionId.FACTION_ETERNITY
    Faction.CIRCLE -> FactionId.FACTION_CIRCLE
  }
}
