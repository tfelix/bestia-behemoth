package net.bestia.zone.workexp

import net.bestia.zone.battle.ecs.exp.GainExp
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.update
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Credits EXP earned outside a fight the way a kill's share is credited: the levies of the master behind the
 * recipient, the guild tax among them, take their cut first, and the rest is gained.
 *
 * A recipient no played master answers for keeps it all, as a kill's credit does.
 */
@Component
class ExpPayout(
  private val masters: MasterEntityResolver,
  private val levies: List<ExpLevy> = emptyList(),
) {

  /** What [pay] touches, for a system that calls it to declare. */
  val reads: ComponentClassSet = setOf(Master::class, Account::class, OwnedBestia::class) + levies.flatMap { it.reads }
  val writes: ComponentClassSet = setOf(GainExp::class)

  /** @return the EXP [recipientId] kept */
  fun pay(world: World, recipientId: EntityId, amount: Int): Int {
    if (amount <= 0) return 0

    return pay(world, recipientId, masters.masterEntityOf(world, recipientId), amount)
  }

  /** As [pay], for a caller that already resolved the master. */
  fun pay(world: World, recipientId: EntityId, masterEntityId: EntityId?, amount: Int): Int {
    if (amount <= 0) return 0

    val kept = masterEntityId?.let { master -> levies.fold(amount) { left, levy -> levy.levy(world, master, left) } } ?: amount
    if (kept > 0) {
      // Deferred like a kill's EXP, so two payouts in one tick add up instead of the second replacing the first.
      world.defer { world.update(recipientId, { GainExp() }) { it.value += kept } }
    }

    return kept
  }
}
