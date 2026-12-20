package net.bestia.zone.workexp

import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.config.WorkExpConfig
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import java.time.Clock
import kotlin.math.floor
import kotlin.math.min

/**
 * Pays EXP for work, and only while the master behind the worker plays: a bestia working for a master who is away
 * earns nothing.
 *
 * Every payout draws on the master's one effort bank, whoever worked and whatever the work was, so a master and its
 * bestias crafting, building and gathering at once still earn no faster than the bank refills.
 *
 * The guild levy applies as it does to kill EXP, so working funds the guild like fighting does.
 */
@Component
class WorkExpService(
  private val calculator: WorkExpCalculator,
  private val config: WorkExpConfig,
  private val masters: MasterEntityResolver,
  private val payout: ExpPayout,
  private val clock: Clock = Clock.systemUTC(),
) {

  /** What [award] touches, for a system that calls it to declare. */
  val reads: ComponentClassSet = setOf(Master::class, Level::class) + payout.reads
  val writes: ComponentClassSet = setOf(WorkExpLedger::class, WorkExpCarry::class) + payout.writes

  /**
   * Pays [effortSeconds] of work of [kind] done by [workerId], at the level of whoever [kind] pays.
   *
   * @return the EXP kept after the levies
   */
  fun award(world: World, workerId: EntityId, effortSeconds: Double, kind: WorkKind = WorkKind.CRAFT): Int {
    if (effortSeconds <= 0.0) return 0
    val master = masters.masterEntityOf(world, workerId) ?: return 0
    val payee = if (kind.paysWorker) workerId else master
    val level = world.get(payee, Level::class)?.level ?: return 0

    val effort = min(effortSeconds, calculator.effortCap(level))
    // The copy of a master of another node cannot keep a ledger: the work then pays nothing.
    if (world.isGhost(master)) return 0
    val ledger = world.get(master, WorkExpLedger::class) ?: world.add(master, WorkExpLedger())
    val paid = ledger.draw(clock.millis(), effort, config.bankSeconds)
    if (paid <= 0.0) return 0

    val carry = world.get(payee, WorkExpCarry::class) ?: world.add(payee, WorkExpCarry())
    val owed = carry.exp + calculator.exactPayout(level, paid, kind)
    val earned = floor(owed)
    carry.exp = owed - earned

    return payout.pay(world, payee, master, earned.toInt())
  }
}
