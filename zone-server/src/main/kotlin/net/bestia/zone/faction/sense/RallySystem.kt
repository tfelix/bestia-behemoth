package net.bestia.zone.faction.sense

import net.bestia.zone.casting.sense.SenseKind
import net.bestia.zone.casting.sense.SenseMark
import net.bestia.zone.casting.sense.SenseMarksSMSG
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** Shows every online member its Order's rally once, also a member who comes online while the rally lasts. */
@Component
class RallySystem(
  private val rallies: FactionRallies,
  private val out: OutMessageProcessor,
) : System {
  override val phase = Phase.UPKEEP
  override val schedule: Schedule = Schedule.EverySeconds(2f)

  override val reads: ComponentClassSet = setOf(Account::class, FactionMembership::class)
  override val writes: ComponentClassSet = emptySet()

  /** The rally each master entity was shown. A master that enters the world is a new entity, so it is shown again. */
  private val shown = HashMap<EntityId, Long>()

  override fun update(world: World, deltaTime: Float) {
    val online = HashSet<EntityId>()
    world.query(Account::class, FactionMembership::class).each { master ->
      online.add(master)
      val rally = get<FactionMembership>().faction?.let { rallies.activeFor(it) } ?: return@each
      if (shown.put(master, rally.id) != rally.id) {
        val mark = SenseMark(SenseKind.RALLY, rally.eastMetres, rally.northMetres, label = rally.caller)
        out.sendToPlayer(get<Account>().accountId, SenseMarksSMSG(listOf(mark), rallies.secondsLeft(rally)))
      }
    }
    shown.keys.retainAll(online)
  }
}
