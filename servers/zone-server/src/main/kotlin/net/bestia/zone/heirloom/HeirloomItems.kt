package net.bestia.zone.heirloom

import net.bestia.zone.cluster.news.NodeNews
import net.bestia.zone.cluster.news.NewsListener
import jakarta.annotation.PreDestroy
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.worldgen.history.Names
import net.bestia.zone.heirloom.persistence.HeirloomCopy
import net.bestia.zone.heirloom.persistence.HeirloomCopyRepository
import net.bestia.zone.item.PlayerItemIds
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.ecs.ItemTitles
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemIntent
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.townsfolk.knowledge.ChronicleNames
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentHashMap

/**
 * The copies of heirlooms that masters carry. Each master who looks for a family's heirloom gets a copy of
 * their own, so many can do the same family's quest. Kept in memory for the tick, written behind.
 */
@Service
class HeirloomItems(
  private val worldService: WorldService,
  private val copies: HeirloomCopyRepository,
  private val items: ItemTemplateRegistry,
  private val asyncJobExecutor: AsyncJobExecutor,
  /** Null on a node that is alone. */
  private val news: NodeNews? = null,
) : ItemTitles, NewsListener<HeirloomItems.News> {

  sealed class News {
    data class Copied(val copy: HeirloomCopy) : News()

    data class Forgotten(val instanceIds: List<Long>) : News()
  }

  override val hears = News::class

  override fun heard(news: News) {
    when (news) {
      is News.Copied -> byCopy[news.copy.itemInstanceId] = news.copy
      is News.Forgotten -> news.instanceIds.forEach(byCopy::remove)
    }
  }


  private val byCopy = ConcurrentHashMap<Long, HeirloomCopy>()

  init {
    ItemTitles.install(this)
  }

  @PreDestroy
  fun uninstall() {
    ItemTitles.uninstall(this)
  }

  fun restoreAll() {
    byCopy.clear()
    copies.findAll().forEach { byCopy[it.itemInstanceId] = it }
    LOG.info { "Restored ${byCopy.size} heirloom copies" }
  }

  /** The item a copy of [heirloom] is, or null when it is missing from the catalogue. */
  fun itemIdOf(heirloom: Heirloom): Long? = items.idOf(HeirloomLook.of(heirloom).identifier)

  /** What the fallen soldier was called, in the tongue of the town his family lives in. */
  fun ancestorOf(heirloom: Heirloom): String = ancestorOf(heirloom.settlement, heirloom.ancestorSeed)

  /** A new copy of [heirloom] for [masterId], ready to be given, or null when its item is missing. */
  fun copyFor(masterId: Long, heirloom: Heirloom): CreateItemIntent? {
    val itemId = itemIdOf(heirloom) ?: return null
    val copy = HeirloomCopy(
      PlayerItemIds.next(), heirloom.site, heirloom.order, heirloom.settlement, heirloom.ancestorSeed, heirloom.house, masterId,
    )
    byCopy[copy.itemInstanceId] = copy
    asyncJobExecutor.submit(JOB_KEY) { copies.save(copy) }
    news?.tell(News.Copied(copy))

    return CreateItemIntent(itemId, 1, freshId = copy.itemInstanceId)
  }

  /** Whether [masterId] still carries a copy of [heirloom]: one is enough. */
  fun hasCopy(masterId: Long, heirloom: Heirloom): Boolean {
    return byCopy.values.any { it.masterId == masterId && it.site == heirloom.site && it.order == heirloom.order }
  }

  /** The fallen soldier whose heirloom the held item [uniqueId] is, or null for anything else. */
  fun remainsOf(uniqueId: Long): Pair<Int, Int>? {
    return byCopy[uniqueId]?.let { it.site to it.order }
  }

  fun forget(instanceIds: Collection<Long>) {
    val known = instanceIds.filter { byCopy.remove(it) != null }
    if (known.isNotEmpty()) news?.tell(News.Forgotten(known))
  }

  /** "Bram's locket", or "Signet of House Ashford" for a family that claims an old house. */
  override fun of(uniqueId: Long): String? {
    val copy = byCopy[uniqueId] ?: return null
    val chronicle = worldService.generated.world.chronicle
    val house = copy.house?.let { ChronicleNames.houseOf(chronicle, it) }
    if (house != null) return "Signet of House $house"

    return "${ancestorOf(copy.settlement, copy.ancestorSeed)}'s ${HeirloomLook.of(copy.house, copy.ancestorSeed).noun}"
  }

  private fun ancestorOf(settlement: Int, ancestorSeed: Long): String {
    val chronicle = worldService.generated.world.chronicle
    return Names.townsperson(ancestorSeed, ChronicleNames.cultureOfSettlement(chronicle, settlement))
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
    const val JOB_KEY = "heirloom-copies"
  }
}
