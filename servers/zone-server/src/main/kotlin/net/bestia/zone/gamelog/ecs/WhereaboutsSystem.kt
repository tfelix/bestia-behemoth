package net.bestia.zone.gamelog.ecs

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.gamelog.GameEvent
import net.bestia.zone.gamelog.GameEventKind
import net.bestia.zone.gamelog.GameLog
import net.bestia.zone.gamelog.Whereabouts
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.world.time.BestiaClock
import org.springframework.stereotype.Component

/** Notes where every master is, and once per game day that it was there at all. */
@Component
class WhereaboutsSystem(
  private val whereabouts: Whereabouts,
  private val gameLog: GameLog,
  private val clock: BestiaClock,
) : System {

  private val lastDayOf = HashMap<Long, Long>()

  override val phase = Phase.UPKEEP
  override val schedule: Schedule = Schedule.EverySeconds(1f)
  override val reads: ComponentClassSet = setOf(Master::class, Position::class)
  override val writes: ComponentClassSet = emptySet()

  override fun update(world: World, deltaTime: Float) {
    val today = clock.now().absoluteDay.toLong()
    world.query(Master::class, Position::class).each { _ ->
      val masterId = get<Master>().masterId
      whereabouts.seen(masterId, get<Position>().toVec3L())
      if (lastDayOf.put(masterId, today) != today) {
        gameLog.record(GameEvent(GameEventKind.SEEN, masterId, amount = today))
      }
    }
  }
}
