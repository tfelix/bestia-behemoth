package net.bestia.zone.cluster.handoff

import kotlin.random.Random
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cluster.ghost.GhostFeed
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.ecs.core.World
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.EntityId
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.concurrent.CompletableFuture

/**
 * Lets a player drive an entity of its master that another node simulates: the session goes to that node, and
 * the entities stay where they are. The session is always on the node of the entity the player drives.
 *
 * The session ends here before any node is asked, so no two nodes play it. This node does not know who holds
 * the entity, so it asks every node: only the one that simulates it takes the session. When none does, the
 * session is set up here again.
 */
@Component
class SessionSwitch(
  private val world: World,
  private val link: NodeLink,
  private val sessions: ConnectionInfoService,
  private val played: PlayedSessions,
  private val ghosts: GhostFeed,
  @Lazy private val cancels: SessionCancels,
  @Lazy private val hooks: DrivenEntityHooks,
) {

  private class Switching(val asked: SessionImage, val before: SessionImage, val nodes: List<Int>) {
    var tries = 0
  }

  /** Read and written on the tick. */
  private val switching = HashMap<Long, Switching>()

  /** When each account last asked, so a client cannot make its session leave and come back many times a second. */
  private val askedAtNanos = HashMap<Long, Long>()

  /**
   * On the tick.
   *
   * @return false when there is no other node to ask; the session did not change
   */
  fun driveElsewhere(world: World, accountId: Long, entityId: EntityId): Boolean {
    // A second click while the first is on its way.
    if (accountId in switching) return true

    val now = System.nanoTime()
    askedAtNanos.values.removeIf { now - it > MIN_GAP_NANOS }
    if (askedAtNanos.putIfAbsent(accountId, now) != null) return true

    val holder = world.ghostOwnerOf(entityId)
    val nodes = if (holder != null) listOf(holder) else link.connectedPeers().map { it.nodeId }
    if (nodes.isEmpty()) return false

    val before = played.leave(world, accountId, travelling = emptySet(), played.gatewayOf(accountId))
    val entry = Switching(before.driving(entityId, moveId = Random.nextLong()), before, nodes)
    switching[accountId] = entry
    played.endHere(accountId).whenComplete { _, _ -> this.world.post { ask(entry) } }

    return true
  }

  private fun ask(entry: Switching) {
    entry.tries++
    val offer = encode(entry.asked)
    val answers = entry.nodes.associateWith { link.call(it, LinkTopic.SESSION_MOVE, offer) }

    CompletableFuture.allOf(*answers.values.toTypedArray()).whenComplete { _, _ ->
      world.post { answered(this, entry, answers.mapValues { (_, answer) -> read(answer) }) }
    }
  }

  /** @return null when the node did not answer; it may have taken the session all the same */
  private fun read(answer: CompletableFuture<ByteArray>): Boolean? {
    return runCatching { answer.join().single() == SessionArrivals.TAKEN }.getOrNull()
  }

  private fun answered(world: World, entry: Switching, answers: Map<Int, Boolean?>) {
    val accountId = entry.asked.accountId
    val takenBy = answers.entries.firstOrNull { it.value == true }?.key

    when {
      takenBy != null -> {
        switching.remove(accountId)
        hooks.released(world, accountId, entry.before.activeEntityId)
        // At once, not with the next round: the new node judges what the player does by its master.
        ghosts.showNow(world, takenBy, entry.asked.masterEntityId)
        played.playsOn(entry.asked, takenBy)
      }

      answers.values.any { it == null } && entry.tries < MAX_TRIES -> ask(entry)

      else -> {
        // A node that did not answer may have taken the session all the same.
        answers.filterValues { it == null }.keys.forEach { cancels.send(it, accountId, entry.asked.moveId) }
        LOG.info { "No node holds entity ${entry.asked.activeEntityId} for account $accountId; it stays on this node" }
        played.backHere(world, entry.before).whenComplete { _, _ ->
          this.world.post { switching.remove(accountId) }
          hooks.notFound(accountId)
        }
      }
    }
  }

  private fun encode(session: SessionImage): ByteArray {
    val bytes = ByteArrayOutputStream()
    DataOutputStream(bytes).use(session::writeTo)

    return bytes.toByteArray()
  }

  private companion object {
    val LOG = KotlinLogging.logger { }

    /** A node that answers nothing is asked again: it sets the session up once, however often it is asked. */
    const val MAX_TRIES = 3

    const val MIN_GAP_NANOS = 1_000_000_000L
  }
}
