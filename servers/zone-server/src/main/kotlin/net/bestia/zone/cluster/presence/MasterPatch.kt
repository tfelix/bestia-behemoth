package net.bestia.zone.cluster.presence

import net.bestia.zone.ecs.core.Component
import net.bestia.zone.util.AccountId

/** Sets [component] on the master [accountId] plays, or takes the component of type [removed] off it. */
data class MasterPatch(
  val accountId: AccountId,
  val masterId: Long,
  val component: Component?,
  val removed: String?,
)
