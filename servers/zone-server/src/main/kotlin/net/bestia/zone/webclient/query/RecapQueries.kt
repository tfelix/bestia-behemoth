package net.bestia.zone.webclient.query

import net.bestia.bus.contract.ZoneAnswer
import net.bestia.zone.doomsday.DoomEnding
import net.bestia.zone.doomsday.persistence.WorldLegacyRepository
import net.bestia.zone.recap.WorldRecap
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.time.BestiaClock
import org.springframework.stereotype.Service

/** What is told of a world: to players once it has ended, to a GM while it runs. */
@Service
class RecapQueries(
  private val owned: OwnedMasters,
  private val legacies: WorldLegacyRepository,
  private val recap: WorldRecap,
  private val worldService: WorldService,
  private val clock: BestiaClock,
) {

  /** Null when the master is not the asker's. */
  fun recap(accountId: Long, masterId: Long): ZoneAnswer.Recap? {
    val master = owned.find(accountId, masterId) ?: return null
    val ended = legacies.findTopByOrderByEndedAtDesc()
      ?: return ZoneAnswer.Recap(null, null, saved = false, master.name, world = emptyList(), own = emptyList())

    val world = recap.ofWorld(ended.worldId)
    return ZoneAnswer.Recap(
      worldName = ended.worldName,
      lastDay = world.lastOrNull { it.kind == WorldRecap.LAST_DAY }?.day,
      saved = ended.ending == DoomEnding.SAVED,
      masterName = master.name,
      world = world,
      own = recap.ofMaster(ended.worldId, masterId),
    )
  }

  fun worldRecords(): ZoneAnswer.WorldRecords {
    val world = worldService.record
    val today = WorldRecap.dayOf(clock.now().absoluteDay.toLong())
    return ZoneAnswer.WorldRecords(world.name, today, recap.ofWorldInFull(world.id))
  }
}
