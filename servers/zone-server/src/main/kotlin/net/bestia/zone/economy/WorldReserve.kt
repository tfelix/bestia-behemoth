package net.bestia.zone.economy

import net.bestia.zone.cluster.news.NodeNews
import net.bestia.zone.cluster.news.NewsListener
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
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * The counterparty that makes the coin supply finite.
 *
 * A town's treasury moves for reasons that are not a player: [TreasuryDirector] refills or drains it, and it
 * trades with the world beyond the map. Every such coin is drawn from here or paid back here, so a town only
 * gains what the reserve no longer has.
 *
 * Every node of a cluster charges the one stored reserve. So a node saves what it changed, not what it holds,
 * and learns from each save what the others changed. Saved on the economy sweep: a crash costs under a minute of
 * charges, which `ShopTradeIntentSystem` already accepts.
 *
 * Tick thread only, but for the two sums a metrics scrape reads.
 */
@Service
class WorldReserve(
  private val money: WorldMoneySupply,
  private val store: ReserveStore,
  private val worldService: WorldService,
  private val asyncJobExecutor: AsyncJobExecutor,
  private val metrics: GameMetrics = GameMetrics(),
  /** Null on a node that is alone. */
  private val news: NodeNews? = null,
) : CoinReserve, NewsListener<WorldReserve.BalancedThrough> {

  /** Told so that a node which takes over the daily balancing does not balance a day again. */
  data class BalancedThrough(val day: Double)

  override val hears = BalancedThrough::class

  override fun heard(news: BalancedThrough) {
    balancedThrough = news.day
  }

  private var balancedThrough: Double? = null


  private data class Change(val reserve: Double, val goldReleased: Double) {

    val isNone: Boolean
      get() {
        return reserve == 0.0 && goldReleased == 0.0
      }

    operator fun plus(other: Change): Change {
      return Change(reserve + other.reserve, goldReleased + other.goldReleased)
    }
  }

  /** How one save ended. [totals] is null when it failed. */
  private class Outcome(val save: Long, val totals: ReserveStore.Totals?)

  /** What this node counts on: the stored sums plus its own changes not yet stored. */
  @Volatile
  private var balance: Double = 0.0

  @Volatile
  private var released: Double = 0.0

  private var stored = ReserveStore.Totals(0.0, 0.0)

  private var unsaved = NO_CHANGE

  /** Changes handed to a save that has not reported back, by save number. */
  private val beingSaved = HashMap<Long, Change>()

  private val outcomes = ConcurrentLinkedQueue<Outcome>()

  private var saves = 0L

  private var dayUnsaved = false

  /** Set when the reserve starts again: the next save replaces the row, as there is nothing to add to. */
  @Volatile
  private var startsAgain = false

  /** Coins' worth of gold minting has taken out of the ground; what I23 adds to the NPC side's opening coin. */
  val goldReleased: Double
    get() {
      return released
    }

  /** The game-day [TreasuryDirector] last ran for. Kept here because it is part of this row. */
  var balancedThroughDay: Double?
    get() {
      return balancedThrough
    }
    set(value) {
      balancedThrough = value
      dayUnsaved = true
      if (value != null) news?.tell(BalancedThrough(value))
    }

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
    unsaved += Change(reserve = -coins, goldReleased = 0.0)
    metrics.reserveCharged(coins, source)
  }

  override fun mint(goldValue: Double, struck: Double) {
    released += goldValue
    unsaved += Change(reserve = 0.0, goldReleased = goldValue)
    charge(struck - goldValue, CoinSource.MINT)
  }

  fun flush() {
    takeOutcomes()

    if (startsAgain) {
      saveOpeningRow()
      return
    }
    if (unsaved.isNone && !dayUnsaved) return

    val change = unsaved
    val day = balancedThroughDay.takeIf { dayUnsaved }
    val save = ++saves
    val taken = asyncJobExecutor.trySubmit(JOB_KEY) { outcomes.add(Outcome(save, addToStored(change, day))) }
    // A full queue drops the job. The change stays unsaved and goes with the next flush.
    if (!taken) return

    beingSaved[save] = change
    unsaved = NO_CHANGE
    dayUnsaved = false
  }

  private fun addToStored(change: Change, day: Double?): ReserveStore.Totals? {
    return try {
      store.add(change.reserve, change.goldReleased, day)
    } catch (e: Exception) {
      LOG.error(e) { "The world reserve could not be saved; its change is kept for the next save" }
      null
    }
  }

  private fun takeOutcomes() {
    var learned = false
    while (true) {
      val outcome = outcomes.poll() ?: break
      // No entry: the save is from before the reserve started again.
      val change = beingSaved.remove(outcome.save) ?: continue

      if (outcome.totals == null) {
        unsaved += change
        dayUnsaved = true
      } else {
        stored = outcome.totals
      }
      learned = true
    }
    if (!learned) return

    val ownUnstored = beingSaved.values.fold(unsaved) { sum, change -> sum + change }
    balance = stored.reserve + ownUnstored.reserve
    released = stored.goldReleased + ownUnstored.goldReleased
  }

  private fun saveOpeningRow() {
    val row = WorldTreasury(
      reserve = balance,
      goldReleased = released,
      balancedThroughDay = balancedThroughDay,
      worldShapeVersion = worldService.record.shapeVersion,
      pipelineVersion = worldService.record.pipelineVersion,
    )
    val taken = asyncJobExecutor.trySubmit(JOB_KEY) { overwriteStored(row) }
    if (!taken) return

    stored = ReserveStore.Totals(row.reserve, row.goldReleased)
    unsaved = NO_CHANGE
    beingSaved.clear()
    dayUnsaved = false
    startsAgain = false
  }

  private fun overwriteStored(row: WorldTreasury) {
    try {
      store.overwrite(row)
    } catch (e: Exception) {
      LOG.error(e) { "The world reserve's opening row could not be saved; the next save tries again" }
      startsAgain = true
    }
  }

  fun load() {
    val row = store.find()
    if (row != null && belongsHere(row)) {
      stored = ReserveStore.Totals(row.reserve, row.goldReleased)
      balance = row.reserve
      released = row.goldReleased
      balancedThrough = row.balancedThroughDay
      dayUnsaved = false
      LOG.info { "World reserve: ${balance.toLong()} coin(s) not yet handed out" }
      return
    }

    if (row != null) {
      // Discarded rather than carried over: a reserve counted against a different world's treasuries is
      // not a smaller number, it is a meaningless one.
      store.deleteAll()
      LOG.warn { "The world reserve does not belong to this world; started again from its opening balance" }
    }

    reset()
  }

  private fun belongsHere(row: WorldTreasury): Boolean {
    return row.worldShapeVersion == worldService.record.shapeVersion &&
      row.pipelineVersion == worldService.record.pipelineVersion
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
    startsAgain = true
    LOG.info { "World reserve opens at ${balance.toLong()} coin(s)" }
  }

  private companion object {
    /** One key, so the flushes of a single row cannot land out of order. */
    const val JOB_KEY = 0L

    val NO_CHANGE = Change(reserve = 0.0, goldReleased = 0.0)

    val LOG = KotlinLogging.logger { }
  }
}
