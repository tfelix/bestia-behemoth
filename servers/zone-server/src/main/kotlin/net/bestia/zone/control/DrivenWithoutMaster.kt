package net.bestia.zone.control

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.cluster.handoff.MasterHolders
import net.bestia.zone.cluster.handoff.MasterOrderTaker
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.VanishEntitySMSG
import net.bestia.zone.message.AccountTaskExecutor
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.session.NoActiveSessionException
import net.bestia.zone.util.EntityId
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * Looks after the players that drive a bestia here while this node has no copy of their master: the node of
 * the master is down, or lost the master in a restart. First every node is asked for it; the one that has it
 * sends the copy again. A master no node has is gone from the world, so the play ends as after a logout and
 * the player selects the master again.
 */
@Component
class DrivenWithoutMaster(
  private val world: World,
  private val sessions: ConnectionInfoService,
  private val ownedCells: OwnedCells,
  private val holders: MasterHolders,
  private val taker: MasterOrderTaker,
  private val inbox: AccountTaskExecutor,
  private val outMessageProcessor: OutMessageProcessor,
) {

  /** Read and written on the tick. */
  private val roundsWithout = HashMap<Long, Int>()

  @Scheduled(fixedDelay = ROUND_MILLIS)
  fun round() {
    if (ownedCells.ownsTheWholeWorld()) return

    world.post { look(this) }
  }

  private fun look(world: World) {
    val without = sessions.activeMasters().filterKeys { accountId -> masterOf(accountId)?.let { !world.isAlive(it) } == true }

    roundsWithout.keys.retainAll(without.keys)
    for ((accountId, masterId) in without) {
      val rounds = roundsWithout.merge(accountId, 1, Int::plus)!!
      val masterEntityId = masterOf(accountId) ?: continue
      if (rounds < ROUNDS_BEFORE_ASKING) continue

      holders.ask(accountId, masterId, masterEntityId).thenAccept { holder ->
        if (holder == null && rounds >= ROUNDS_BEFORE_THE_END) this.world.post { end(this, accountId, masterEntityId) }
      }
    }
  }

  private fun masterOf(accountId: Long): EntityId? {
    return try {
      sessions.getSelectedMasterEntityId(accountId)
    } catch (_: NoActiveSessionException) {
      null
    }
  }

  private fun end(world: World, accountId: Long, masterEntityId: EntityId) {
    if (masterOf(accountId) != masterEntityId || world.isAlive(masterEntityId)) return

    LOG.warn { "No node holds master entity $masterEntityId of account $accountId; its play ends here" }
    roundsWithout.remove(accountId)
    // What a logout sends when the master has left the world.
    outMessageProcessor.sendToPlayer(accountId, VanishEntitySMSG(masterEntityId, VanishEntitySMSG.VanishKind.GONE))
    inbox.onSessionChange(accountId) { taker.playIsOver(accountId) }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }

    const val ROUND_MILLIS = 5_000L

    /** A copy that is a round late is no reason to ask. */
    const val ROUNDS_BEFORE_ASKING = 2

    /** 20 s: longer than a link takes to come back, far shorter than a node takes to start. */
    const val ROUNDS_BEFORE_THE_END = 4
  }
}
