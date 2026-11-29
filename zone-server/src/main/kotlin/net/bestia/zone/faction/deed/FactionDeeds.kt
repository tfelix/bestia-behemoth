package net.bestia.zone.faction.deed

import net.bestia.zone.ecs.core.World
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Credits a deed to the whole Order of the master who did it, for the Covenant week, and to the master's own rank.
 * A bestia's deed is its master's. Tick thread; the tally is saved off it.
 */
@Component
class FactionDeeds(
  private val config: FactionConfig,
  private val weeks: CovenantWeeks,
  private val tallies: DeedTallies,
  private val jobs: AsyncJobExecutor,
  sessions: ConnectionInfoService,
  private val masters: MasterEntityResolver = MasterEntityResolver(sessions),
) {

  fun record(world: World, actor: EntityId, deed: FactionDeed, province: Int) {
    val master = masters.masterEntityOf(world, actor) ?: return
    val membership = world.get(master, FactionMembership::class) ?: return
    if (membership.faction != deed.faction) {
      return
    }

    val points = config.deeds.pointsFor(deed)
    world.add(master, membership.copy(rankPoints = membership.rankPoints + points))

    val week = weeks.current()
    jobs.submit(key = deed.faction) { tallies.add(deed, province, week, points) }
  }
}
