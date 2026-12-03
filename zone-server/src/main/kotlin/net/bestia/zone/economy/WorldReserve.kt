package net.bestia.zone.economy

import net.bestia.zone.entity.GameMetrics
import net.bestia.zone.entity.GameMetrics.CoinSource
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.world.WorldRecreatedEvent
import net.bestia.zone.world.WorldService
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Service
import kotlin.math.max
import org.springframework.core.annotation.Order
import net.bestia.zone.economy.persistence.WorldTreasury
import net.bestia.zone.economy.persistence.WorldTreasuryRepository

/**
 * The counterparty that makes the coin supply finite.
 *
 * A town's treasury moves for reasons that are not a player: [TreasuryDirector] refills or drains it, and it
 * trades with the world beyond the map. Every such coin is drawn from here or paid back here, so a town only
 * gains what the reserve no longer has.
 *
 * Held in memory and flushed on the economy sweep rather than written per change. The reserve moves on
 * every catch-up of every town, and `ShopTradeIntentSystem` already states what a crash may cost: under
 * a minute of trades replayed as though they had not happened.
 */
@Service
class WorldReserve(
  private val money: WorldMoneySupply,
  private val repository: WorldTreasuryRepository,
  private val worldService: WorldService,
  private val asyncJobExecutor: AsyncJobExecutor,
  private val metrics: GameMetrics = GameMetrics(),
) : CoinReserve {

  /** Volatile so the metrics scrape can read it off the tick thread. */
  @Volatile
  private var balance: Double = 0.0

  @Volatile
  private var released: Double = 0.0

  /** Coins' worth of gold minting has taken out of the ground; what I23 adds to the NPC side's opening coin. */
  val goldReleased: Double
    get() {
      return released
    }

  /** The game-day [TreasuryDirector] last ran for. Kept here because it is part of this row. */
  var balancedThroughDay: Double? = null
    set(value) {
      field = value
      dirty = true
    }

  private var dirty: Boolean = false

  /** Never negative: a shortfall is the reserve being empty, not the world owing itself money. */
  override fun available(): Double {
    return max(0.0, balance)
  }

  /**
   * Moves [coins] out of the reserve and into whoever gained them - or back, for a negative amount.
   *
   * The caller has already moved the other side. This is the half that keeps the total constant, so it
   * must be called for every gain that did not come from another purse.
   */
  override fun charge(coins: Double, source: CoinSource) {
    if (coins == 0.0) return

    balance -= coins
    dirty = true
    metrics.reserveCharged(coins, source)
  }

  override fun mint(goldValue: Double, struck: Double) {
    released += goldValue
    charge(struck - goldValue, CoinSource.MINT)
    dirty = true
  }

  fun flush() {
    if (!dirty) return

    val saved = balance
    val savedReleased = released
    val savedBalancedDay = balancedThroughDay
    dirty = false
    asyncJobExecutor.submit(JOB_KEY) {
      repository.save(
        WorldTreasury(
          reserve = saved,
          goldReleased = savedReleased,
          balancedThroughDay = savedBalancedDay,
          worldShapeVersion = worldService.record.shapeVersion,
          pipelineVersion = worldService.record.pipelineVersion,
        )
      )
    }
  }

  fun load() {
    val stored = repository.findById(WorldTreasury.SINGLETON).orElse(null)
    val belongsHere = stored != null &&
      stored.worldShapeVersion == worldService.record.shapeVersion &&
      stored.pipelineVersion == worldService.record.pipelineVersion

    if (belongsHere) {
      balance = stored.reserve
      released = stored.goldReleased
      balancedThroughDay = stored.balancedThroughDay
      LOG.info { "World reserve: ${balance.toLong()} coin(s) not yet handed out" }
      return
    }

    if (stored != null) {
      // Discarded rather than carried over: a reserve counted against a different world's treasuries is
      // not a smaller number, it is a meaningless one.
      repository.deleteAll()
      LOG.warn { "The world reserve does not belong to this world; started again from its opening balance" }
    }

    reset()
  }

  @EventListener
  @Order(WorldRecreatedEvent.ListenerOrder.RESERVE)
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    reset()
  }

  private fun reset() {
    balance = money.reserveAtCreation
    released = 0.0
    balancedThroughDay = null
    dirty = true
    LOG.info { "World reserve opens at ${balance.toLong()} coin(s)" }
  }

  private companion object {
    /** One key, so the flushes of a single row cannot land out of order. */
    const val JOB_KEY = 0L

    val LOG = KotlinLogging.logger { }
  }
}
