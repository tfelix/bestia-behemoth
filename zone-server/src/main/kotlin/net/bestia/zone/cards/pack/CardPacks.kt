package net.bestia.zone.cards.pack

import com.fasterxml.jackson.databind.PropertyNamingStrategies
import com.fasterxml.jackson.databind.json.JsonMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import com.fasterxml.jackson.module.kotlin.kotlinModule
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.persistence.CardRarity
import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Service
import java.io.InputStream
import java.util.Random

/**
 * `card_packs.yml`: what a First Hunt booster and each starter deck hold.
 *
 * The file is read at construction. Its item names and the card pools are resolved on first use, after the importer
 * wrote the item table. [CardPackValidator] makes that first use happen at boot.
 */
@Service
class CardPacks(private val items: ItemTemplateRegistry) {

  enum class Pool { WELLSPRING, COMMON, UNCOMMON, RARE }

  data class Booster(val itemId: Long, val slots: List<Slot>, val ultraRareChance: Double)

  data class Slot(val pool: Pool, val cards: Int)

  /** [cards] are copies by rules card id. */
  data class Starter(val itemId: Long, val deckName: String, val cards: Map<Int, Int>)

  private lateinit var file: PacksFile

  val booster: Booster by lazy {
    Booster(itemIdOf(file.booster.item), file.booster.slots, file.booster.ultraRareChance)
  }

  val starters: List<Starter> by lazy {
    file.starters.map { Starter(itemIdOf(it.item), it.deckName, it.cards) }
  }

  /** Rules ids by pool. Species cards are in none: they only drop from mobs. */
  val pools: Map<Pool, List<Int>> by lazy {
    val boosterCards = items.all().filter { it.isCard && it.cardSpecies == null }
    fun rulesIdsOf(rarity: CardRarity): List<Int> {
      return boosterCards.filter { it.cardRarity == rarity }.mapNotNull { it.cardRulesId }.sorted()
    }
    val wellsprings = file.booster.wellsprings.sorted()

    mapOf(
      Pool.WELLSPRING to wellsprings,
      Pool.COMMON to rulesIdsOf(CardRarity.COMMON) - wellsprings.toSet(),
      Pool.UNCOMMON to rulesIdsOf(CardRarity.UNCOMMON),
      Pool.RARE to rulesIdsOf(CardRarity.RARE),
    )
  }

  val ultraRares: List<Int> by lazy {
    items.all().filter { it.isCard && it.cardSpecies == null && it.cardRarity == CardRarity.ULTRA_RARE }
      .mapNotNull { it.cardRulesId }
      .sorted()
  }

  private val itemIdByRulesId: Map<Int, Long> by lazy {
    items.all().filter { it.isCard }.associate { it.cardRulesId!! to it.id }
  }

  @PostConstruct
  fun load() {
    ClassPathResource(RESOURCE).inputStream.use { loadFrom(it) }
    LOG.info { "Loaded the First Hunt booster and ${file.starters.size} starter decks" }
  }

  /** Reads a `card_packs.yml` from [input]: the real one at boot, a small one in a test. */
  internal fun loadFrom(input: InputStream) {
    file = MAPPER.readValue(input, PacksFile::class.java)
  }

  /** The rules ids of one fresh booster, slot by slot. */
  fun drawBooster(random: Random): List<Int> {
    val ultraRare = random.nextDouble() < booster.ultraRareChance

    return booster.slots.flatMap { slot ->
      val pool = if (slot.pool == Pool.RARE && ultraRare) ultraRares else pools.getValue(slot.pool)
      List(slot.cards) { pool[random.nextInt(pool.size)] }
    }
  }

  /** Null for a rules id no item carries. */
  fun itemIdOf(rulesId: Int): Long? {
    return itemIdByRulesId[rulesId]
  }

  fun starterOf(itemId: Long): Starter? {
    return starters.firstOrNull { it.itemId == itemId }
  }

  private fun itemIdOf(identifier: String): Long {
    return requireNotNull(items.idOf(identifier)) { "$RESOURCE names $identifier, which items.yml does not have" }
  }

  internal data class PacksFile(val booster: BoosterDto, val starters: List<StarterDto> = emptyList())

  internal data class BoosterDto(
    val item: String,
    val wellsprings: List<Int>,
    val slots: List<Slot>,
    val ultraRareChance: Double,
  )

  internal data class StarterDto(val item: String, val deckName: String, val cards: Map<Int, Int>)

  private companion object {
    private val LOG = KotlinLogging.logger { }
    const val RESOURCE = "card_packs.yml"

    val MAPPER: JsonMapper = JsonMapper.builder(YAMLFactory())
      .addModule(kotlinModule())
      .propertyNamingStrategy(PropertyNamingStrategies.KEBAB_CASE)
      .build()
  }
}
