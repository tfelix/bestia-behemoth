package net.bestia.zone.townworks

import net.bestia.zone.cluster.news.NodeNews
import net.bestia.zone.cluster.news.NewsListener
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.townworks.persistence.TownWorkDonorRecord
import net.bestia.zone.townworks.persistence.TownWorkDonorRecordRepository
import net.bestia.zone.townworks.persistence.TownWorkRecord
import net.bestia.zone.townworks.persistence.TownWorkRecordRepository
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.world.WorldRecreatedEvent
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.SettlementFates
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Service
import java.time.Instant

/**
 * How far every town's works are funded, and which stand built. A fallen town forgets its works.
 *
 * Tick-thread only, like `SettlementTreasuries`. Donations are rare, so each one is written at once in a job keyed
 * on its town.
 */
@Service
class TownWorks(
  private val works: TownWorkRecordRepository,
  private val donors: TownWorkDonorRecordRepository,
  private val worldService: WorldService,
  private val asyncJobExecutor: AsyncJobExecutor,
  private val fates: SettlementFates,
  /** Null on a node that is alone. */
  private val news: NodeNews? = null,
) : NewsListener<TownWorks.Given> {

  /** One donation, with what the work stands at after it. A town's fall is not told: every node sees that itself. */
  data class Given(val settlement: Int, val work: TownWork, val donated: Long, val built: Boolean, val donor: Donor)

  override val hears = Given::class

  override fun heard(news: Given) {
    val entry = progress.getOrPut(Key(news.settlement, news.work)) { Progress() }
    entry.donated = news.donated
    entry.built = news.built
    entry.donors[news.donor.masterId] = news.donor
  }


  /** What one master gave to one work, all donations together. */
  data class Donor(val masterId: Long, val name: String, val coins: Long, val firstGivenAt: Instant)

  private data class Key(val settlement: Int, val work: TownWork)

  private class Progress(var donated: Long = 0, var built: Boolean = false, val donors: MutableMap<Long, Donor> = HashMap())

  private val progress = HashMap<Key, Progress>()

  init {
    fates.onFell(::forget)
  }

  fun isBuilt(settlement: Int, work: TownWork): Boolean {
    if (fates.hasFallen(settlement)) return false

    return progress[Key(settlement, work)]?.built == true
  }

  fun donatedTo(settlement: Int, work: TownWork): Long {
    return progress[Key(settlement, work)]?.donated ?: 0
  }

  fun givenBy(settlement: Int, work: TownWork, masterId: Long): Long {
    return progress[Key(settlement, work)]?.donors?.get(masterId)?.coins ?: 0
  }

  /** The biggest donors first, and whoever gave first on a tie. */
  fun topDonors(settlement: Int, work: TownWork, count: Int): List<Donor> {
    val donors = progress[Key(settlement, work)]?.donors?.values ?: return emptyList()

    return donors.sortedWith(compareByDescending<Donor> { it.coins }.thenBy { it.firstGivenAt }).take(count)
  }

  /**
   * Books [coins] a master gave to a work, and builds it once [goal] is reached.
   *
   * @return true when this donation finished the work
   */
  fun record(settlement: Int, work: TownWork, masterId: Long, masterName: String, coins: Long, goal: Long, now: Instant): Boolean {
    val key = Key(settlement, work)
    val entry = progress.getOrPut(key) { Progress() }
    entry.donated += coins

    val before = entry.donors[masterId]
    val donor = before?.copy(name = masterName, coins = before.coins + coins) ?: Donor(masterId, masterName, coins, now)
    entry.donors[masterId] = donor

    val finishes = !entry.built && entry.donated >= goal
    if (finishes) {
      entry.built = true
      LOG.info { "Town $settlement finished its $work with ${entry.donors.size} donor(s)" }
    }
    save(key, entry, donor)
    news?.tell(Given(settlement, work, entry.donated, entry.built, donor))
    return finishes
  }

  fun loadAll() {
    val shapeVersion = worldService.record.shapeVersion
    val pipelineVersion = worldService.record.pipelineVersion
    fun belongsHere(shape: Long, pipeline: Long): Boolean {
      return shape == shapeVersion && pipeline == pipelineVersion
    }

    val (validWorks, orphanedWorks) = works.findAll().partition { belongsHere(it.worldShapeVersion, it.pipelineVersion) }
    val (validDonors, orphanedDonors) = donors.findAll().partition { belongsHere(it.worldShapeVersion, it.pipelineVersion) }

    for (row in validWorks) {
      progress[Key(row.id.settlement, row.id.work)] = Progress(row.donated, row.built)
    }
    for (row in validDonors) {
      val entry = progress[Key(row.id.settlement, row.id.work)] ?: continue
      entry.donors[row.id.masterId] = Donor(row.id.masterId, row.masterName, row.coins, row.firstGivenAt)
    }

    if (orphanedWorks.isNotEmpty() || orphanedDonors.isNotEmpty()) {
      // Settlement indices are re-used by the next world, so a surviving row would belong to a different town.
      works.deleteAll(orphanedWorks)
      donors.deleteAll(orphanedDonors)
      LOG.warn { "${orphanedWorks.size} town work row(s) do not belong to this world; discarded" }
    }

    LOG.info { "Loaded ${progress.size} town work(s), ${progress.values.count { it.built }} built" }
  }

  @EventListener
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    progress.clear()
  }

  /** Called when [settlement] falls: its works start again from nothing if it ever rises again. */
  fun forget(settlement: Int) {
    val fallen = progress.keys.filter { it.settlement == settlement }
    if (fallen.isEmpty()) return

    fallen.forEach(progress::remove)
    asyncJobExecutor.submit(settlement.toLong()) {
      donors.deleteAllByIdSettlement(settlement)
      works.deleteAllByIdSettlement(settlement)
    }
    LOG.info { "Town $settlement fell and lost ${fallen.size} work(s)" }
  }

  private fun save(key: Key, entry: Progress, donor: Donor) {
    val shapeVersion = worldService.record.shapeVersion
    val pipelineVersion = worldService.record.pipelineVersion
    val workRow = TownWorkRecord(TownWorkRecord.Key(key.settlement, key.work), entry.donated, entry.built, shapeVersion, pipelineVersion)
    val donorRow = TownWorkDonorRecord(
      TownWorkDonorRecord.Key(key.settlement, key.work, donor.masterId),
      donor.name, donor.coins, donor.firstGivenAt, shapeVersion, pipelineVersion,
    )

    asyncJobExecutor.submit(key.settlement.toLong()) {
      works.save(workRow)
      donors.save(donorRow)
    }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
