package net.bestia.zone.questgen.cult

import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.observe.DeedFact
import net.bestia.zone.entity.observe.DeedObserver
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.fact.FactRef
import net.bestia.zone.fact.FactService
import net.bestia.zone.fact.FactSource
import net.bestia.zone.identity.ecs.Account
import org.springframework.stereotype.Component

/**
 * The idol at a persecuted cult's sanctuary carries its sign, which its hidden faithful know each other by. A
 * master who prays there learns it. Tick thread.
 */
@Component
class CultSigns(
  private val faithful: HiddenFaithful,
  private val facts: FactService,
) : DeedObserver {

  override fun onDeed(world: World, deed: DeedFact) {
    val cult = deed.target.takeIf { deed.deed == DeedFact.Deed.EXAMINED && it.kind == WorldTarget.Kind.SANCTUARY }?.key?.toIntOrNull() ?: return
    if (faithful.of(cult).isEmpty()) return
    val account = world.get(deed.actorId, Account::class)?.accountId ?: return

    facts.learnAsPlayed(account, signOf(cult), FactSource.CARRIER)
  }

  companion object {
    fun signOf(cult: Int): FactRef {
      return FactRef(FactRef.Subject.CULT, cult.toLong(), FactRef.Aspect.TALE)
    }
  }
}
