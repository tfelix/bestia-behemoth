package net.bestia.zone.blackboard.bounty

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.observe.CatchObserver
import net.bestia.zone.entity.observe.KillFact
import net.bestia.zone.entity.observe.KillObserver
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.place.ecs.Place
import org.springframework.stereotype.Component

/**
 * Pays bounties on the tick: the signer who dealt the most damage to the bestia earns it, whoever landed the last
 * hit or set the trap - a catch ends a target like a kill. A bestia's damage counts for its master. The pay itself
 * is written off the tick.
 */
@Component
class BountyKillObserver(
  private val bounties: OpenBounties,
  private val commissions: BountyCommissions,
  private val masters: MasterEntityResolver,
  private val jobs: AsyncJobExecutor,
) : KillObserver, CatchObserver {

  override val reads: ComponentClassSet = setOf(Master::class, Account::class, OwnedBestia::class, Place::class)
  override val writes: ComponentClassSet = emptySet()

  override fun onCaught(world: World, catch: KillFact) {
    onKill(world, catch)
  }

  override fun onKill(world: World, kill: KillFact) {
    val onLair = kill.denFeatureId?.let(bounties::ofLair).orEmpty()
    val open = bounties.ofSpecies(kill.speciesId)
    if (open.isEmpty() && onLair.isEmpty()) {
      return
    }
    val shares = masterShares(world, kill)

    if (onLair.isNotEmpty()) {
      val byMaster = shares.mapKeys { it.key.masterId }
      onLair.forEach { questId -> jobs.submit(questId) { commissions.lairKilled(questId, byMaster) } }
    }

    for (bounty in open) {
      val killerPlace = shares.keys.firstOrNull()?.let { world.get(it.entityId, Place::class)?.place }
      if (bounty.area?.contains(killerPlace, kill.position) == false) continue
      val earner = shares.filterKeys { it.masterId in bounty.signers }.maxByOrNull { it.value }?.key ?: continue

      jobs.submit(earner.masterId) { commissions.recordKill(bounty.questId, earner.masterId) }
    }
  }

  private data class Attacker(val entityId: Long, val masterId: Long)

  /** The damage share of every master, its bestias' damage included. */
  private fun masterShares(world: World, kill: KillFact): Map<Attacker, Float> {
    val shares = HashMap<Attacker, Float>()
    kill.damageShares.forEach { (attacker, share) ->
      val masterEntityId = masters.masterEntityOf(world, attacker) ?: return@forEach
      val masterId = world.get(masterEntityId, Master::class)?.masterId ?: return@forEach
      shares.merge(Attacker(masterEntityId, masterId), share, Float::plus)
    }

    return shares
  }
}
