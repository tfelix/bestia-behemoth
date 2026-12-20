package net.bestia.zone.economy

import net.bestia.zone.cluster.news.NodeNews
import net.bestia.zone.cluster.news.NewsListener
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.world.settlement.SettlementFates
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.SettlementSiteIndex
import org.springframework.stereotype.Service
import net.bestia.zone.economy.persistence.SettlementLedger
import net.bestia.zone.economy.persistence.SettlementLedgerRepository

/**
 * The books of every settlement that has any, and the only place one is created or destroyed.
 *
 * ### Lazy catch-up is the whole design
 *
 * A settlement is brought up to date when somebody asks about it, not on a world tick, and that is the
 * same answer as ticking it every day because [EconomyStep] is a semigroup over the interval. So a town
 * nobody has visited for a week costs nothing until they walk in, and then costs one catch-up.
 *
 * ### Reading cannot create a row
 *
 * I18. Not by care at the call sites but structurally: a settlement with no row is at its reference,
 * stepping a state that is at its reference leaves it there, and [rememberIfWorthIt] only keeps what is
 * outside the tolerance. Nothing a reader can do produces the first non-zero deviation - only a trade or
 * player damage does.
 *
 * Tick-thread only, like the registries it sits beside; the maps are plain and unsynchronised. A change
 * only marks the settlement; [flush] writes it later through [AsyncJobExecutor], keyed on the settlement
 * so two writes cannot land out of order.
 */
@Service
class SettlementEconomyService(
  private val catalogue: EconomyCatalogue,
  private val step: EconomyStep,
  private val damage: SettlementCapacity,
  private val sites: SettlementSiteIndex,
  private val money: MoneySupply,
  private val reserve: CoinReserve,
  private val treasuries: SettlementTreasuries,
  private val repository: SettlementLedgerRepository,
  private val asyncJobExecutor: AsyncJobExecutor,
  private val worldService: WorldService,
  private val clock: BestiaClock,
  private val fates: SettlementFates = SettlementFates.NONE,
  private val priceBand: TownPriceBand = TownPriceBand(EconomyConfig()),
  /** Both null on a node that is alone: it keeps every town's books. */
  private val ownTowns: OwnTowns? = null,
  private val news: NodeNews? = null,
) : NewsListener<SettlementEconomyService.News> {

  sealed class News {
    /** Goods or coin moved at a town on a node that does not keep its books. The node that does books it. */
    data class Moved(val settlement: Int, val stock: Map<String, Double>, val coins: Double) : News()

    /** What a town's ledger is after its node saved it; null when it is back at its reference. */
    data class Ledger(val settlement: Int, val state: LedgerState?) : News()
  }

  override val hears = News::class

  override fun heard(news: News) {
    when (news) {
      is News.Moved -> if (isOwn(news.settlement)) bookMove(news)
      is News.Ledger -> if (!isOwn(news.settlement)) mirror(news.settlement, news.state)
    }
  }

  fun isOwn(settlement: Int): Boolean {
    return ownTowns?.isOwn(settlement) ?: true
  }

  /** Adds [coins] to the treasury of a town whose books another node keeps. For the daily balancing. */
  fun sendCoins(settlement: Int, coins: Double) {
    if (coins == 0.0) return
    treasuries.mirror(settlement, treasuries.of(settlement, referenceOf(settlement)?.treasury ?: 0.0) + coins)
    news?.tell(News.Moved(settlement, emptyMap(), coins))
  }

  private fun bookMove(move: News.Moved) {
    val reference = referenceOf(move.settlement)
    // A fallen town has no market left, but its coin is still counted.
    if (reference == null || move.stock.isEmpty()) {
      treasuries.set(move.settlement, treasuries.of(move.settlement, reference?.treasury ?: 0.0) + move.coins)
      return
    }

    val current = advance(move.settlement, reference, clock.now().absoluteDay)
    val stock = current.deltaStock + move.stock.mapValues { (commodity, units) -> (current.deltaStock[commodity] ?: 0.0) + units }
    book(move.settlement, current.copy(deltaStock = stock, treasury = current.treasury + move.coins))
  }

  /** With whether the town has a row: this node may keep its books next, see [TownBooksLeaveWithTheGround]. */
  private fun mirror(settlement: Int, state: LedgerState?) {
    if (state != null) {
      live[settlement] = state
      stored.add(settlement)
    } else {
      live.remove(settlement)
      stored.remove(settlement)
    }
  }


  /** Only settlements away from their reference. A town at rest is absent, exactly as its row is. */
  private val live = HashMap<Int, LedgerState>()

  private val references = HashMap<Int, SettlementReference>()

  /** Settlements whose ledger changed since the last [flush]. */
  private val dirty = HashSet<Int>()

  /** Settlements that have a row, so returning to the reference knows whether there is one to delete. */
  private val stored = HashSet<Int>()

  val trackedSettlements: Int get() = live.size

  @Volatile
  private var disturbedAtFlush: Int = 0

  /** [trackedSettlements] as of the last [flush]: [live] is the tick thread's and the metrics scrape is not. */
  val disturbedSettlements: Int
    get() {
      return disturbedAtFlush
    }

  /**
   * What a settlement's shelves look like right now, or null for a place with no economy at all.
   *
   * The books are caught up on the way, because a price read off a stale deviation is a price from
   * whenever the town was last looked at.
   */
  fun marketOf(settlement: Int): SettlementMarket? {
    val reference = referenceOf(settlement) ?: return null
    val today = clock.now().absoluteDay

    val state = advance(settlement, reference, today)
    val wealth = priceBand.wealthOf(state.treasury, reference.treasury)

    return SettlementMarket(catalogue, reference, state, today.mod(YEAR), wealth)
  }

  /**
   * The shop window of the settlement at ([x], [y]) in position units, or null out in the country.
   *
   * The one entry point a trade uses, so the settlement a player buys from is decided by where they are
   * standing and never by anything the client sends.
   */
  fun shopAt(x: Long, y: Long): Pair<Int, Shop>? {
    val settlement = sites.siteCovering(x, y)?.index ?: return null
    val reference = referenceOf(settlement) ?: return null
    val market = marketOf(settlement) ?: return null

    return settlement to Shop(catalogue, market, reference)
  }

  /**
   * Moves [units] of a commodity and [coins] between a settlement and a player.
   *
   * I6 and I7 in one place: what the player takes leaves the ledger and what they pay enters the
   * treasury, both exactly, because there is only one statement doing each. The books are brought up to
   * date first, so a trade in a town nobody has visited for a week is settled against today's prices and
   * not last week's.
   *
   * This is one of only two ways a settlement first gets a row - the other is player damage. Everything
   * else in this class can only move a row that already exists, or delete it.
   */
  fun settle(settlement: Int, commodity: String, units: Int, coins: Long, selling: Boolean) {
    val reference = referenceOf(settlement) ?: return
    val today = clock.now().absoluteDay
    val current = advance(settlement, reference, today)

    val moved = units.toDouble() * if (selling) 1.0 else -1.0
    val paid = coins.toDouble() * if (selling) -1.0 else 1.0

    change(
      settlement,
      current,
      current.copy(
        deltaStock = current.deltaStock + (commodity to (current.deltaStock[commodity] ?: 0.0) + moved),
        treasury = current.treasury + paid,
      )
    )
  }

  /**
   * Pays a reward out of the settlement's own purse: [share] of what it holds today, and never more than [cap].
   * The coins leave the treasury, so nothing is minted. Tick thread, like [settle].
   *
   * @return the coins paid, 0 for a fallen or an empty town
   */
  fun payReward(settlement: Int, share: Double, cap: Long): Long {
    val reference = referenceOf(settlement) ?: return 0
    val current = advance(settlement, reference, clock.now().absoluteDay)
    val paid = minOf(cap, (current.treasury * share).toLong()).coerceAtLeast(0)
    if (paid > 0) {
      change(settlement, current, current.copy(treasury = current.treasury - paid))
    }

    return paid
  }

  /**
   * Takes [units] of a commodity a town asked for into its stock and pays for them out of its purse: up to
   * [wantedCoins], and never more than it holds. Tick thread, like [settle].
   *
   * @return the coins paid
   */
  fun takeDelivery(settlement: Int, commodity: String, units: Int, wantedCoins: Long): Long {
    val reference = referenceOf(settlement) ?: return 0
    val current = advance(settlement, reference, clock.now().absoluteDay)
    val paid = minOf(wantedCoins, current.treasury.toLong()).coerceAtLeast(0)

    change(
      settlement,
      current,
      current.copy(
        deltaStock = current.deltaStock + (commodity to (current.deltaStock[commodity] ?: 0.0) + units),
        treasury = current.treasury - paid,
      )
    )

    return paid
  }

  /**
   * Pays for work a town asked for out of its purse: up to [wantedCoins], and never more than it holds. Tick
   * thread, like [settle].
   *
   * @return the coins paid
   */
  fun payFor(settlement: Int, wantedCoins: Long): Long {
    val reference = referenceOf(settlement) ?: return 0
    val current = advance(settlement, reference, clock.now().absoluteDay)
    val paid = minOf(wantedCoins, current.treasury.toLong()).coerceAtLeast(0)
    if (paid > 0) {
      change(settlement, current, current.copy(treasury = current.treasury - paid))
    }

    return paid
  }

  /**
   * Takes [coins] a player gave into the settlement's purse: [payFor] the other way round. Tick thread, like
   * [settle].
   *
   * @return false for a town with no books, such as a fallen one, so the caller pays them elsewhere
   */
  fun receive(settlement: Int, coins: Long): Boolean {
    val reference = referenceOf(settlement) ?: return false
    val current = advance(settlement, reference, clock.now().absoluteDay)
    change(settlement, current, current.copy(treasury = current.treasury + coins))

    return true
  }

  /**
   * The derived path this settlement's ledger is a deviation from, cached per settlement. Null for a fallen
   * town, which has nobody left to trade: its shops close and its books stop where they were.
   */
  fun referenceOf(settlement: Int): SettlementReference? {
    if (fates.hasFallen(settlement)) return null
    references[settlement]?.let { return it }

    val summary = sites.siteOf(settlement)?.population ?: return null
    if (summary.population <= 0) return null

    return SettlementReference.of(
      catalogue = catalogue,
      settlement = settlement,
      population = summary.population,
      wealth = summary.wealth,
      traffic = summary.traffic,
      treasury = money.treasuryFor(summary.population, summary.wealth),
    ).also { references[settlement] = it }
  }

  /**
   * Brings every settlement that has a row up to today, and forgets the ones that have come back.
   *
   * What stops the table growing without bound: a town a player wrecked and walked away from decays on
   * its own and deletes itself, with nobody having to remember to sweep it.
   */
  fun catchUpAll() {
    // Damaged settlements as well as the ones already written down. A town whose fields were burnt
    // while nobody was there has no row yet, and without this it would not get one until somebody
    // happened to walk in - and would then only ever be a day behind, however long the fire burnt.
    val wanted = (live.keys + damage.damagedSettlements()).filter(::isOwn)
    if (wanted.isEmpty()) return

    val today = clock.now().absoluteDay
    for (settlement in wanted) {
      val reference = referenceOf(settlement) ?: continue
      advance(settlement, reference, today)
    }
  }

  fun loadAll() {
    val shapeVersion = worldService.record.shapeVersion
    val pipelineVersion = worldService.record.pipelineVersion

    val (valid, orphaned) = repository.findAll().partition {
      it.worldShapeVersion == shapeVersion && it.pipelineVersion == pipelineVersion
    }

    valid.forEach {
      live[it.settlement] = it.toState()
      stored.add(it.settlement)
    }

    if (orphaned.isNotEmpty()) {
      // Discarded rather than skipped, on `WorldObjectDivergence`'s reasoning and more sharply: indices
      // are dense and re-used, so a surviving row would be applied to a *different* town.
      repository.deleteAll(orphaned)
      LOG.warn { "${orphaned.size} settlement ledger row(s) do not belong to this world; discarded" }
    }

    LOG.info { "Loaded ${live.size} settlement ledger(s)" }
  }

  /** Writes every ledger that changed since the last flush: a save while off its reference, a delete once back. */
  fun flush() {
    disturbedAtFlush = live.size
    if (dirty.isEmpty()) return

    val shapeVersion = worldService.record.shapeVersion
    val pipelineVersion = worldService.record.pipelineVersion

    for (settlement in dirty) {
      val state = live[settlement]

      if (state != null) {
        val row = SettlementLedger.of(settlement, state, shapeVersion, pipelineVersion)
        stored.add(settlement)
        asyncJobExecutor.submit(settlement.toLong()) { repository.save(row) }
      } else if (stored.remove(settlement)) {
        asyncJobExecutor.submit(settlement.toLong()) { repository.deleteById(settlement) }
      }
      news?.tell(News.Ledger(settlement, state))
    }

    dirty.clear()
  }

  private fun advance(settlement: Int, reference: SettlementReference, today: Double): LedgerState {
    val ledger = live[settlement] ?: atReference(reference, today)
    val current = ledger.copy(treasury = treasuries.of(settlement, reference.treasury))
    // A copy of another node's books: that node steps the town.
    if (!isOwn(settlement)) return current
    val moved = step.advance(reference, current, today, reserve.available())

    // Less than a day since the last step: nothing moved, and nothing needs remembering.
    if (moved === current) return current

    // The other half of every coin the step moved. Trade beyond the map is paid by, and paid to, the reserve.
    reserve.charge(moved.treasury - current.treasury, CoinSource.SETTLEMENT)
    book(settlement, moved)

    return moved
  }

  /** Books [after] here, or shows it here and sends what moved to the node that keeps the town's books. */
  private fun change(settlement: Int, before: LedgerState, after: LedgerState) {
    if (isOwn(settlement)) {
      book(settlement, after)
      return
    }

    treasuries.mirror(settlement, after.treasury)
    live[settlement] = after
    val stock = after.deltaStock
      .mapValues { (commodity, units) -> units - (before.deltaStock[commodity] ?: 0.0) }
      .filterValues { it != 0.0 }
    news?.tell(News.Moved(settlement, stock, after.treasury - before.treasury))
  }

  /** The treasury always; the ledger only while it is away from the reference. */
  private fun book(settlement: Int, state: LedgerState) {
    treasuries.set(settlement, state.treasury)
    rememberIfWorthIt(settlement, state)
  }

  private fun rememberIfWorthIt(settlement: Int, state: LedgerState) {
    val worthKeeping = !state.isNegligible(STOCK_TOLERANCE, PRICE_TOLERANCE)

    if (worthKeeping) {
      live[settlement] = state
      dirty.add(settlement)
      return
    }

    if (live.remove(settlement) != null) {
      dirty.add(settlement)
      LOG.debug { "Settlement $settlement is back at its reference; ledger dropped" }
    }
  }

  /**
   * Where a settlement with no row starts: at its reference, as of one day ago.
   *
   * A day ago rather than now, and that is load bearing. Anchored at now, the first advance is always
   * zero days long - and because a settlement at its reference is not written down, the next call
   * anchors at now again, so a town that is *damaged but has no row yet* could never take its first
   * step and would sit at full price forever with its fields burnt.
   *
   * Harmless for the undamaged case, which is nearly all of them: one sub-step from zero leaves zero,
   * the state is still negligible, and no row appears. I18 holds either way.
   */
  private fun atReference(reference: SettlementReference, today: Double): LedgerState {
    return LedgerState(treasury = reference.treasury, lastStepDay = today - FIRST_STEP_DAYS)
  }

  companion object {
    /** Units of stock below which a settlement counts as being at its reference. */
    const val STOCK_TOLERANCE = 0.5

    /** In log price, so about a twentieth of a percent - well under the smallest coin. */
    const val PRICE_TOLERANCE = 5e-4

    /** How far back a settlement nobody has stepped before is assumed to have been at its reference. */
    private const val FIRST_STEP_DAYS = 1.0

    private val YEAR = Commodity.DAYS_PER_YEAR.toDouble()

    private val LOG = KotlinLogging.logger { }
  }
}
