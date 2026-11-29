package net.bestia.zone.faction.deed

import net.bestia.zone.ecs.core.World
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.FactionService
import net.bestia.zone.faction.covenant.CovenantAttendance
import net.bestia.zone.faction.influence.FactionInfluence
import net.bestia.zone.faction.warzone.WarZones
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Credits a deed to the whole Order of the master who did it, for the Covenant week, and to the master's own rank.
 * A bestia's deed is its master's. Tick thread; the tally is saved off it, and the influence it moves is read again.
 */
@Component
class FactionDeeds(
  private val config: FactionConfig,
  private val factions: FactionService,
  private val weeks: CovenantWeeks,
  private val tallies: DeedTallies,
  private val warZones: WarZones,
  private val influence: FactionInfluence,
  private val attendance: CovenantAttendance,
  private val jobs: AsyncJobExecutor,
  sessions: ConnectionInfoService,
  private val masters: MasterEntityResolver = MasterEntityResolver(sessions),
) {

  fun record(world: World, actor: EntityId, deed: FactionDeed, province: Int, site: DeedSite? = null) {
    val master = masters.masterEntityOf(world, actor) ?: return
    val membership = world.get(master, FactionMembership::class) ?: return
    if (membership.faction != deed.faction) {
      return
    }

    factions.addRankPoints(world, master, config.deeds.pointsFor(deed).toLong())
    credit(deed, province)
    world.get(master, Master::class)?.masterId?.let { masterId ->
      val week = weeks.current()
      jobs.submit(key = deed.faction) { attendance.attend(week, deed.faction, masterId) }
    }
    site?.let { warZones.siteDeed(it.key, deed.faction, it.at) }
  }

  /** For a deed that is the whole Order's work, so no master's rank grows from it. */
  fun credit(deed: FactionDeed, province: Int) {
    val points = config.deeds.pointsFor(deed)
    val week = weeks.current()
    jobs.submit(key = deed.faction) {
      tallies.add(deed, province, week, points)
      influence.refresh()
    }
  }

  /** [credit], worth more where a rival Order did deeds in [province] this week. */
  fun creditContested(deed: FactionDeed, province: Int) {
    val points = config.deeds.pointsFor(deed)
    val factor = config.deeds.contestedFactor
    val week = weeks.current()
    jobs.submit(key = deed.faction) {
      tallies.addContested(deed, province, week, points, factor)
      influence.refresh()
    }
  }
}
