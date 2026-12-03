package net.bestia.zone.economy

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import org.springframework.stereotype.Component

/**
 * Lets the settlements a player has disturbed decay back, and writes every ledger that changed since the
 * last pass - including deleting the rows of those that are back at their reference.
 *
 * ### It reads and writes nothing
 *
 * Deliberately, and it is why this can sit in the schedule for free: the economy is not made of
 * components. Every settlement a player is *near* is caught up by whoever asks about it, which is the
 * same answer by I14 - so all that is left for a system to do is sweep the towns nobody is asking about,
 * which is a walk over a map of the handful that are away from their reference.
 *
 * Without it the table would only ever grow: a village a player wrecked and walked away from would keep
 * its row until somebody happened to visit again.
 */
@Component
class SettlementEconomySystem(
  private val economy: SettlementEconomyService,
  private val director: TreasuryDirector,
  private val treasuries: SettlementTreasuries,
  private val reserve: WorldReserve,
) : System {
  override val phase = Phase.UPKEEP

  /**
   * Rare on purpose. The books move in game-days and the shortest of those is twenty minutes of real
   * time, so anything faster is arithmetic nobody could observe.
   */
  override val schedule: Schedule = Schedule.EverySeconds(30f)

  override val reads: ComponentClassSet = emptySet()

  override val writes: ComponentClassSet = emptySet()

  override fun update(world: World, deltaTime: Float) {
    economy.catchUpAll()
    director.runDue()
    director.publishSnapshot()
    economy.flush()
    treasuries.flush()
    reserve.flush()
  }
}
