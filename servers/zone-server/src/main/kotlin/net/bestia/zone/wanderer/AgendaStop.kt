package net.bestia.zone.wanderer

import net.bestia.worldgen.civ.SettlementTier

/** One entry of a company's agenda. The place is described rather than named, because every world has other towns. */
data class AgendaStop(
  val activities: Set<Activity>,
  val tiers: Set<SettlementTier>,
  val minStayHours: Int,
  val maxStayHours: Int,
  val announcement: Announcement = Announcement.NONE,
) {

  /** Whether a fixed date may use this stop: nobody is invited to watch somebody rest. */
  val isShow: Boolean
    get() {
      return activities != setOf(Activity.REST)
    }
}
