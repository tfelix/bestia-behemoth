package net.bestia.zone.pantheon.deed

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.pantheon.TempleRequests
import net.bestia.zone.pantheon.TempleStocks
import net.bestia.zone.pantheon.TempleTowns
import net.bestia.zone.pantheon.persistence.TempleDeed
import net.bestia.zone.pantheon.persistence.TempleDeedRepository
import net.bestia.zone.persistence.afterCommit
import net.bestia.zone.questgen.QuestgenConfig
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * The deeds a temple's priest counts in place of its god's good, while the temple asks for it. A hunt is noted
 * when it is done and counted when the master tells the priest; goods carried to a neighbour count as they are
 * handed over. Off the tick.
 */
@Service
class TempleDeeds(
  private val repository: TempleDeedRepository,
  private val requests: TempleRequests,
  private val temples: TempleTowns,
  private val stocks: TempleStocks,
  private val inventory: InventoryService,
  private val world: WorldView,
  private val config: QuestgenConfig,
) {

  /** The towns whose temple asks for its good, and [neighbour] is one of the temples nearest it. */
  @Transactional(readOnly = true)
  fun askingNeighboursOf(neighbour: Int): List<Int> {
    return requests.openTowns().filter { neighbour in temples.neighboursOf(it, config.templeNeighbours) }.sorted()
  }

  /**
   * [masterId] hands the priest of [neighbour] the good [home]'s temple asks for. Each unit counts for [home]'s
   * request, and goes into [neighbour]'s stock when its god favours the same good.
   *
   * @return the units handed over: what the master holds, up to what the request still wants
   */
  @Transactional
  fun bringGoods(masterId: Long, masterEntityId: EntityId, home: Int, neighbour: Int): Int {
    if (home !in askingNeighboursOf(neighbour)) return 0
    val good = requests.openOf(home)?.plan?.seed?.need?.itemId ?: return 0
    val held = world.read { looseAmountOf(get(masterEntityId, Inventory::class), good) }
    val units = minOf(held, requests.stillWanted(home))
    if (units <= 0 || !inventory.consumeAll(masterId, listOf(good to units))) return 0

    // Taken out of the bag, so from here the goods count in full or the transaction rolls back.
    check(requests.countDeed(masterId, masterEntityId, home, units) == units) { "The temple of $home did not take $units units" }
    if (stocks.goodOf(neighbour) == good) {
      stocks.fill(neighbour, units)
    }
    afterCommit { world.post { get(masterEntityId, Inventory::class)?.takeAcrossPiles(good, units) } }

    return units
  }

  /** [masterId] hunted the pack of [den] near [town]. Noted for the temple's open request, once. */
  @Transactional
  fun hunted(masterId: Long, town: Int, den: Long) {
    val questId = requests.openOf(town)?.questId ?: return
    if (repository.existsByMasterIdAndQuestIdAndKindAndSubject(masterId, questId, TempleDeed.Kind.HUNT, den)) return

    repository.save(TempleDeed(masterId = masterId, questId = questId, kind = TempleDeed.Kind.HUNT, subject = den))
    LOG.debug { "Master $masterId hunted the pack of den $den for the temple of $town" }
  }

  @Transactional(readOnly = true)
  fun hasHuntsToTell(masterId: Long, town: Int): Boolean {
    return untoldHunts(masterId, town).isNotEmpty()
  }

  /** @return the units the priest of [town] counted for every hunt the master had not told of yet */
  @Transactional
  fun tellHunts(masterId: Long, masterEntityId: EntityId, town: Int): Int {
    val hunts = untoldHunts(masterId, town)
    if (hunts.isEmpty()) return 0

    hunts.forEach { it.counted = true }
    return requests.countDeed(masterId, masterEntityId, town, hunts.size * config.templeHuntUnits)
  }

  private fun untoldHunts(masterId: Long, town: Int): List<TempleDeed> {
    val questId = requests.openOf(town)?.questId ?: return emptyList()

    return repository.findAllByMasterIdAndQuestIdAndKindAndCountedFalse(masterId, questId, TempleDeed.Kind.HUNT)
  }

  private fun looseAmountOf(bag: Inventory?, itemId: Long): Int {
    return bag?.getItems().orEmpty().filter { it.itemId == itemId && it.isStackable }.sumOf { it.amount }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
