package net.bestia.zone.control

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.cluster.handoff.MasterOrderTaker
import net.bestia.zone.cluster.handoff.MasterOrders
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.logout.ecs.DisconnectProtection
import net.bestia.zone.logout.ecs.LogoutIntent
import net.bestia.zone.persistence.PersistAndRemove
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.EntityId
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * Takes a master out of the world when no node has played it for [ROUNDS_ALONE] rounds. A master stays in the
 * world while its player drives a bestia on another node, and that node says when the player left. This is for
 * the word that got lost: the node crashed, or the link was down.
 *
 * Not on a node that holds the whole world: there the session and the master end together.
 */
@Component
class MastersWithoutPlayer(
  private val world: World,
  private val sessions: ConnectionInfoService,
  private val ownedCells: OwnedCells,
  private val taker: MasterOrderTaker,
) {

  /** Read and written on the tick. */
  private val roundsAlone = HashMap<EntityId, Int>()

  @Scheduled(fixedDelay = ROUND_MILLIS)
  fun round() {
    if (ownedCells.ownsTheWholeWorld()) return

    world.post { look(this) }
  }

  private fun look(world: World) {
    val alone = HashSet<EntityId>()
    world.query(Master::class, Account::class).each { id ->
      val isLeaving = world.has(id, LogoutIntent::class) || world.has(id, DisconnectProtection::class) || world.has(id, PersistAndRemove::class)
      if (!isLeaving && !sessions.isPlayingAnywhere(get<Account>().accountId, get<Master>().masterId)) alone += id
    }

    roundsAlone.keys.retainAll(alone)
    for (id in alone) {
      val rounds = roundsAlone.merge(id, 1, Int::plus)!!
      if (rounds < ROUNDS_ALONE) continue

      LOG.warn { "Master entity $id is played on no node; it leaves the world" }
      taker.take(world, id, MasterOrders.Kind.PLAYER_LEFT)
      roundsAlone.remove(id)
    }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }

    const val ROUND_MILLIS = 10_000L

    /** A minute: a node tells its players every few seconds, and a session that changes its node is known on neither for a moment. */
    const val ROUNDS_ALONE = 6
  }
}
