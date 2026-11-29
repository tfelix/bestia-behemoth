package net.bestia.zone.faction.deed

import net.bestia.worldgen.core.Faction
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
    val faction = world.get(master, FactionMembership::class)?.faction ?: return
    if (deed.faction != null && deed.faction != faction) {
      return
    }

    factions.addRankPoints(world, master, config.deeds.pointsFor(deed).toLong())
    credit(deed, province, faction)
    world.get(master, Master::class)?.masterId?.let { masterId ->
      val week = weeks.current()
      jobs.submit(key = faction) { attendance.attend(week, faction, masterId) }
    }
    site?.let { warZones.siteDeed(it.key, faction, it.at) }
  }

  /** For a deed that is the whole Order's work, so no master's rank grows from it. [faction] for any Order's deed. */
  fun credit(deed: FactionDeed, province: Int, faction: Faction = orderOf(deed)) {
    val points = config.deeds.pointsFor(deed)
    val week = weeks.current()
    jobs.submit(key = faction) {
      tallies.add(deed, faction, province, week, points)
      influence.refresh()
    }
  }

  /** [credit], worth more where a rival Order did deeds in [province] this week. */
  fun creditContested(deed: FactionDeed, province: Int) {
    val faction = orderOf(deed)
    val points = config.deeds.pointsFor(deed)
    val factor = config.deeds.contestedFactor
    val week = weeks.current()
    jobs.submit(key = faction) {
      tallies.addContested(deed, faction, province, week, points, factor)
      influence.refresh()
    }
  }

  private fun orderOf(deed: FactionDeed): Faction {
    return requireNotNull(deed.faction) { "$deed can be any Order's: say which" }
  }
}
