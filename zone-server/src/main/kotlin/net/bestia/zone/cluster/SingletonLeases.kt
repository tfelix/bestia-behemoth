package net.bestia.zone.cluster

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.config.ZoneConfig
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * Lets one node of a cluster do a job that must not run twice, such as returning expired auctions.
 *
 * A job asks [holds] and skips its run on false. The ask reads memory only, so the tick may ask too. The
 * leases are renewed with the node's heartbeat; a node that cannot renew stops holding before the lease runs
 * out in the database, so two nodes never hold one lease at the same time.
 */
@Component
class SingletonLeases(
  private val store: LeaseStore,
  private val registration: NodeRegistration,
  private val zone: ZoneConfig,
  private val config: ClusterConfig,
  private val nanoTime: () -> Long = System::nanoTime,
) : JobLeases {

  /** Lease name -> the nanoTime up to which this node holds it. A wanted lease not held yet has [NOT_HELD]. */
  private val heldUntil = ConcurrentHashMap<String, Long>()

  /** Without a node registration there is one zone per database, and it holds everything. */
  override fun holds(name: String): Boolean {
    if (!config.nodeRegistration) return true

    val until = heldUntil.putIfAbsent(name, NOT_HELD) ?: NOT_HELD

    return until != NOT_HELD && nanoTime() - until < 0
  }

  /** Renews every lease a job has asked for, and takes the ones that are free. */
  fun renewAll() {
    if (registration.isSuperseded) {
      heldUntil.replaceAll { _, _ -> NOT_HELD }
      return
    }

    for (name in heldUntil.keys) {
      // Read before the statement: the lease counts from the database's clock, which is no later than this.
      val asked = nanoTime()
      val epoch = store.renewOrTake(name, zone.shardId, registration.incarnation, config.leaseLength)

      val wasHeld = heldUntil[name] != NOT_HELD
      heldUntil[name] = if (epoch == null) NOT_HELD else asked + config.leaseTrusted.toNanos()
      if (epoch != null && !wasHeld) LOG.info { "This node now holds the lease '$name', epoch $epoch" }
      if (epoch == null && wasHeld) LOG.warn { "This node lost the lease '$name'" }
    }
  }

  fun giveUpAll() {
    for (name in heldUntil.keys) {
      if (heldUntil.put(name, NOT_HELD) != NOT_HELD) store.giveUp(name, zone.shardId, registration.incarnation)
    }
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }

    /** `nanoTime` has no fixed zero, so "never" needs a value of its own. */
    const val NOT_HELD = Long.MIN_VALUE
  }
}
