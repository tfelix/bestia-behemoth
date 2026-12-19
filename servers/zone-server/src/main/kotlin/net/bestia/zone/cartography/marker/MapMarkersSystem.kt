package net.bestia.zone.cartography.marker

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Tells every master in the world the marker revision it has not heard yet, so its client fetches the marker tiles
 * again. A master who enters the world is a new entity and hears it at once.
 */
@Component
class MapMarkersSystem(
  private val markers: MapMarkers,
  private val out: OutMessageProcessor,
) : System {
  override val phase = Phase.UPKEEP
  override val schedule: Schedule = Schedule.EverySeconds(1f)

  override val reads: ComponentClassSet = setOf(Account::class, Master::class)
  override val writes: ComponentClassSet = emptySet()

  private val revisionTold = HashMap<EntityId, Long>()

  private var runsSinceToldAgain = 0

  override fun update(world: World, deltaTime: Float) {
    if (++runsSinceToldAgain >= RUNS_BETWEEN_TELLING_AGAIN) {
      runsSinceToldAgain = 0
      markers.tellAgain()
    }

    val revision = markers.revision()
    val message = MapMarkersChangedSMSG(revision)

    val online = HashSet<EntityId>()
    world.query(Master::class, Account::class).each { master ->
      online.add(master)
      if (revisionTold.put(master, revision) != revision) {
        out.sendToPlayer(get<Account>().accountId, message)
      }
    }
    revisionTold.keys.retainAll(online)
  }

  private companion object {
    /** Half a minute at one run a second. */
    const val RUNS_BETWEEN_TELLING_AGAIN = 30
  }
}
