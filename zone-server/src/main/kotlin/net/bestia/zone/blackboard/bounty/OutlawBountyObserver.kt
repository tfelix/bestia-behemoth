package net.bestia.zone.blackboard.bounty

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.observe.OutlawKillObserver
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** Pays the bounties on a marked master to the master who killed it, if that one signed. Written off the tick. */
@Component
class OutlawBountyObserver(
  private val bounties: OpenBounties,
  private val commissions: BountyCommissions,
  private val jobs: AsyncJobExecutor,
) : OutlawKillObserver {

  override val reads: ComponentClassSet = setOf(Master::class)

  override fun onOutlawKilled(world: World, killerMasterEntityId: EntityId, victimMasterEntityId: EntityId) {
    val victim = world.get(victimMasterEntityId, Master::class)?.masterId ?: return
    val open = bounties.ofMaster(victim)
    if (open.isEmpty()) {
      return
    }
    val killer = world.get(killerMasterEntityId, Master::class)?.masterId ?: return

    open.forEach { questId -> jobs.submit(killer) { commissions.outlawKilled(questId, killer) } }
  }
}
