package net.bestia.zone.workexp

import net.bestia.zone.cluster.ghost.ChangeForOwner
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/** How far work on another node drew on the ledger of a master. Never moves it back. */
class WorkPaidUntil(val paidUntilMs: Long) : ChangeForOwner {

  override fun applyTo(world: World, entityId: EntityId) {
    val ledger = world.get(entityId, WorkExpLedger::class) ?: world.add(entityId, WorkExpLedger())
    ledger.paidUntilMs = maxOf(ledger.paidUntilMs, paidUntilMs)
  }
}
