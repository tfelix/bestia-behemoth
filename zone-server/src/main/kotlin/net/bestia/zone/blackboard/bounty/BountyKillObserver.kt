package net.bestia.zone.blackboard.bounty

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.observe.CatchObserver
import net.bestia.zone.entity.observe.KillFact
import net.bestia.zone.entity.observe.KillObserver
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.quest.QuestSigner
import net.bestia.zone.util.EntityId
import net.bestia.zone.worldboss.FreedWorldBosses
import org.springframework.stereotype.Component

/**
 * Pays bounties on the tick: the signer who dealt the most damage to the bestia earns it, whoever landed the last
 * hit or set the trap - a catch ends a target like a kill. A bestia that signed itself earns by its own damage;
 * any other bestia's damage counts for its master. The pay itself is written off the tick.
 */
@Component
class BountyKillObserver(
  private val bounties: OpenBounties,
  private val commissions: BountyCommissions,
  private val jobs: AsyncJobExecutor,
  private val freedBosses: FreedWorldBosses,
) : KillObserver, CatchObserver {

  override val reads: ComponentClassSet = setOf(Master::class, OwnedBestia::class)
  override val writes: ComponentClassSet = emptySet()

  override fun onCaught(world: World, catch: KillFact) {
    onKill(world, catch)
  }

  override fun onKill(world: World, kill: KillFact) {
    // A boss a broken seal let out has no den; its bounty is posted under its board id instead.
    val lairId = kill.denFeatureId ?: kill.speciesId.takeIf { kill.boss }?.let(freedBosses::boardIdOf)
    val onLair = lairId?.let(bounties::ofLair).orEmpty()
    val open = bounties.ofSpecies(kill.speciesId)
    if (open.isEmpty() && onLair.isEmpty()) {
      return
    }

    for (bounty in onLair) {
      val shares = sharesOf(world, kill, bounty.signers)
      jobs.submit(bounty.questId) { commissions.lairKilled(bounty.questId, shares) }
    }

    for (bounty in open) {
      // A species bounty's area is a circle around its board, matched against where the bestia died.
      if (bounty.area?.contains(null, kill.position) == false) continue
      val earner = sharesOf(world, kill, bounty.signers).filterKeys { it in bounty.signers }.maxByOrNull { it.value }?.key
        ?: continue

      jobs.submit(earner.masterId) { commissions.recordKill(bounty.questId, earner) }
    }
  }

  /** Every attacker's share of the damage, by who it counts for. */
  private fun sharesOf(world: World, kill: KillFact, signers: Set<QuestSigner>): Map<QuestSigner, Float> {
    val shares = HashMap<QuestSigner, Float>()
    kill.damageShares.forEach { (attacker, share) ->
      val signer = signerOf(world, attacker, signers) ?: return@forEach
      shares.merge(signer, share, Float::plus)
    }

    return shares
  }

  private fun signerOf(world: World, attacker: EntityId, signers: Set<QuestSigner>): QuestSigner? {
    world.get(attacker, Master::class)?.let { return QuestSigner(it.masterId) }
    val bestia = world.get(attacker, OwnedBestia::class) ?: return null
    val asItself = QuestSigner(bestia.masterId, bestia.playerBestiaId)

    return if (asItself in signers) asItself else QuestSigner(bestia.masterId)
  }
}
