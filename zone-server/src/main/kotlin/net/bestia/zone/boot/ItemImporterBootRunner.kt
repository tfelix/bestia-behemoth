package net.bestia.zone.boot

import net.bestia.zone.battle.gear.ToolKind
import net.bestia.zone.battle.gear.WeaponType
import com.fasterxml.jackson.annotation.JsonProperty
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.item.persistence.Item
import net.bestia.zone.item.persistence.ItemRepository
import net.bestia.zone.battle.Element
import net.bestia.zone.battle.ammo.AmmoType
import net.bestia.zone.battle.gear.ArmorType
import net.bestia.zone.item.persistence.CardRarity
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.material.ItemMaterial
import net.bestia.zone.item.stat.ItemStat
import net.bestia.zone.item.stat.ItemStatCatalog
import net.bestia.zone.crafting.discovery.CraftAxis
import net.bestia.zone.crafting.discovery.CraftVector
import net.bestia.zone.crafting.discovery.MaterialAxes
import net.bestia.zone.item.stat.ItemStatSheet
import net.bestia.zone.item.stat.RandomStatTemplate
import net.bestia.zone.item.stat.StatPool
import org.springframework.boot.CommandLineRunner
import org.springframework.core.annotation.Order
import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Component

/**
 * Imports the items from the single `items.yml` resource into the database, and their stats into the
 * [ItemStatCatalog].
 */
@Component
@Order(100)
class ItemImporterBootRunner(
  itemRepository: ItemRepository,
  private val itemStatCatalog: ItemStatCatalog,
  private val materialAxes: MaterialAxes
) : CommandLineRunner,
  YmlImporterBootRunner<ItemImporterBootRunner.ItemYamlDto, Item>(
    "Item",
    "item",
    itemRepository,
    ItemYamlDto::class.java
  ) {

  data class ItemYamlDto(
    @JsonProperty("item-db-name")
    val identifier: String,
    val id: Long,
    val weight: Int,
    val type: String,
    val script: String? = null,
    @JsonProperty("equip-slot")
    val equipSlot: String? = null,
    @JsonProperty("base-level")
    val baseLevel: Int = 1,
    /** The level a wearer needs; every EQUIP item names one and nothing else may. */
    @JsonProperty("min-level")
    val minLevel: Int? = null,
    @JsonProperty("max-durability")
    val maxDurability: Int = 0,
    @JsonProperty("novice-only")
    val noviceOnly: Boolean = false,
    val bound: Boolean = false,
    @JsonProperty("armor-type")
    val armorType: ArmorType? = null,
    val material: ItemMaterial,
    @JsonProperty("attack-range")
    val attackRange: Int? = null,
    @JsonProperty("two-handed")
    val twoHanded: Boolean = false,
    @JsonProperty("weapon-type")
    val weaponType: WeaponType? = null,
    @JsonProperty("tool")
    val toolKind: ToolKind? = null,
    @JsonProperty("ammo-type")
    val ammoType: AmmoType? = null,
    val element: Element? = null,
    val description: String? = null,

    /** The client's text for what a special item does, and a cursed one's price; the script does the work. */
    val effect: String? = null,
    val drawback: String? = null,

    /**
     * Whether fresh grants of this item merge into a stack. Omit it and the type decides, which is right for
     * everything whose identity is only its template.
     *
     * Set it to `false` for an item something else hangs per-instance state off - a chart's surveyed ground
     * lives on a row keyed by its `item_instance`, so two charts that merged into one stack would be one chart
     * and one orphaned row.
     */
    val stackable: Boolean? = null,

    /** Base properties: what makes a weapon a weapon and armor armor. They do not raise the item level. */
    val attack: Int = 0,
    @JsonProperty("magic-attack")
    val magicAttack: Int = 0,
    val defense: Int = 0,
    @JsonProperty("magic-defense")
    val magicDefense: Int = 0,

    /** Fixed bonuses on top, such as `STR: 4`. They raise the item level. */
    val stats: Map<ItemStat, Int> = emptyMap(),

    /** What a copy may roll when it is made. Only gear rolls. */
    @JsonProperty("random-stats")
    val randomStats: RandomStatsDto? = null,

    /** Where this item sits in the crafting feature space when it is used as a material. */
    @JsonProperty("craft-axes")
    val craftAxes: Map<CraftAxis, Double> = emptyMap(),

    /** The First Hunt card this item is: the id of the card in the rules file the card table deals. */
    @JsonProperty("card-rules-id")
    val cardRulesId: Int? = null,

    @JsonProperty("card-rarity")
    val cardRarity: CardRarity? = null,

    /** The mob identifier a Bestiarium card shows. */
    @JsonProperty("card-species")
    val cardSpecies: String? = null
  ) {

    /**
     * Required on gear rather than defaulted, so a new piece cannot slip in wearable from level 1 because
     * somebody forgot the line. Anything that is not worn has no use for one.
     */
    fun minLevelFor(type: Item.ItemType): Int {
      if (type != Item.ItemType.EQUIP) {
        require(minLevel == null) { "item '$identifier' is $type and must not declare a min-level" }
        return 1
      }

      return requireNotNull(minLevel) { "item '$identifier' is EQUIP and must declare its min-level" }
    }

    fun toStatSheet(): ItemStatSheet {
      require(randomStats == null || type.uppercase() == Item.ItemType.EQUIP.name) {
        "item '$identifier' has random-stats but is no EQUIP item"
      }
      require(randomStats == null || stackable != true) {
        "item '$identifier' has random-stats but is stackable: rolled copies cannot share a pile"
      }

      return ItemStatSheet(
        baseLevel = baseLevel,
        attack = attack,
        magicAttack = magicAttack,
        defense = defense,
        magicDefense = magicDefense,
        stats = stats,
        randomStats = randomStats?.toTemplate(identifier)
      )
    }
  }

  data class RandomStatsDto(
    val affixes: List<AffixDto> = emptyList(),
    val sockets: List<Int> = emptyList()
  ) {

    fun toTemplate(identifier: String): RandomStatTemplate {
      try {
        return RandomStatTemplate(affixes.map { it.toSlot() }, sockets)
      } catch (ex: IllegalArgumentException) {
        throw IllegalArgumentException("item '$identifier' has invalid random-stats: ${ex.message}", ex)
      }
    }
  }

  /** Names either a [pool] or a single [stat] to roll. */
  data class AffixDto(
    val pool: StatPool? = null,
    val stat: ItemStat? = null,
    val chance: Int = 100,
    val min: Int = 1,
    val max: Int? = null
  ) {

    fun toSlot(): RandomStatTemplate.Slot {
      require((pool == null) != (stat == null)) { "an affix names either a pool or a stat, not both or neither" }
      val candidates = pool?.stats ?: listOf(stat!!)

      return RandomStatTemplate.Slot(candidates, chance, min, max)
    }
  }

  /**
   * Wrapper for the single `items.yml` file which holds all items under a top-level `items` list.
   */
  data class ItemsYmlFile(
    val items: List<ItemYamlDto> = emptyList()
  )

  override fun run(vararg args: String?) {
    super.run(*args)
    val items = loadYmlItems()
    itemStatCatalog.load(items.associate { it.id to it.toStatSheet() })
    materialAxes.load(items.filter { it.craftAxes.isNotEmpty() }.associate { it.id to CraftVector(it.craftAxes) })
  }

  override fun loadYmlItems(): List<ItemYamlDto> {
    val objectMapper = createYmlMapper()

    ClassPathResource(ITEMS_RESOURCE).inputStream.use { stream ->
      return objectMapper.readValue(stream, ItemsYmlFile::class.java).items
    }
  }

  /**
   * Copies an edited YML item over the row that already carries its id.
   *
   * The base class hands back the *managed* entity and re-saves that same object, so this has to **assign**
   * - returning `true` without writing anything, which is what this used to do, made the import log say
   * "1 updated" while the database kept the old values. `import()` is not transactional, so `entity` is
   * detached and the save is a merge; there is no dirty checking to fall back on.
   *
   * The identity columns are deliberately not touched. `id` is what inventories, loot tables and item
   * instances reference, and `identifier` is the key this row was matched on in the first place.
   */
  override fun tryUpdate(dto: ItemYamlDto, entity: Item): Boolean {
    val type = getType(dto)
    val equipSlot = getEquipSlot(dto)

    val needsUpdate = entity.weight != dto.weight
      || entity.type != type
      || entity.script != dto.script
      || entity.equipSlot != equipSlot
      || entity.baseLevel != dto.baseLevel
      || entity.minLevel != minLevelOf(dto, type)
      || entity.maxDurability != dto.maxDurability
      || entity.noviceOnly != dto.noviceOnly
      || entity.bound != dto.bound
      || entity.armorType != dto.armorType
      || entity.material != dto.material
      || entity.attackRange != dto.attackRange
      || entity.twoHanded != dto.twoHanded
      || entity.weaponType != dto.weaponType
      || entity.toolKind != dto.toolKind
      || entity.ammoType != dto.ammoType
      || entity.element != dto.element
      || entity.description != dto.description
      || entity.stackable != stackableOf(dto, type)
      || entity.cardRulesId != dto.cardRulesId
      || entity.cardRarity != dto.cardRarity
      || entity.cardSpecies != dto.cardSpecies

    if (!needsUpdate) {
      return false
    }

    entity.weight = dto.weight
    entity.type = type
    entity.script = dto.script
    entity.equipSlot = equipSlot
    entity.baseLevel = dto.baseLevel
    entity.minLevel = minLevelOf(dto, type)
    entity.maxDurability = dto.maxDurability
    entity.noviceOnly = dto.noviceOnly
    entity.bound = dto.bound
    entity.armorType = dto.armorType
    entity.material = dto.material
    entity.attackRange = dto.attackRange
    entity.twoHanded = dto.twoHanded
    entity.weaponType = dto.weaponType
    entity.toolKind = dto.toolKind
    entity.ammoType = dto.ammoType
    entity.element = dto.element
    entity.description = dto.description
    // Follows the type unless the yml overrides it - an item changed from EQUIP to ETC that kept
    // `stackable = false` would silently stop merging in the inventory.
    entity.stackable = stackableOf(dto, type)
    entity.cardRulesId = dto.cardRulesId
    entity.cardRarity = dto.cardRarity
    entity.cardSpecies = dto.cardSpecies
    entity.validate()

    return true
  }

  override fun getYmlIdentifier(dto: ItemYamlDto): String {
    return dto.identifier
  }

  override fun getEntityIdentifier(entity: Item): String {
    return entity.identifier
  }

  override fun getYmlId(dto: ItemYamlDto): Long {
    return dto.id
  }

  override fun newEntity(dto: ItemYamlDto): Item {
    return Item(
      id = dto.id,
      identifier = dto.identifier,
      weight = dto.weight,
      type = getType(dto),
      script = dto.script,
      equipSlot = getEquipSlot(dto),
      baseLevel = dto.baseLevel,
      minLevel = minLevelOf(dto, getType(dto)),
      maxDurability = dto.maxDurability,
      noviceOnly = dto.noviceOnly,
      bound = dto.bound,
      armorType = dto.armorType,
      material = dto.material,
      attackRange = dto.attackRange,
      twoHanded = dto.twoHanded,
      weaponType = dto.weaponType,
      toolKind = dto.toolKind,
      ammoType = dto.ammoType,
      element = dto.element,
      description = dto.description,
      stackable = stackableOf(dto, getType(dto)),
      cardRulesId = dto.cardRulesId,
      cardRarity = dto.cardRarity,
      cardSpecies = dto.cardSpecies
    )
  }

  private fun minLevelOf(dto: ItemYamlDto, type: Item.ItemType): Int = dto.minLevelFor(type)

  private fun stackableOf(dto: ItemYamlDto, type: Item.ItemType): Boolean =
    dto.stackable ?: (type != Item.ItemType.EQUIP)

  private fun getType(dto: ItemYamlDto): Item.ItemType {
    return try {
      Item.ItemType.valueOf(dto.type.uppercase())
    } catch (ex: IllegalArgumentException) {
      LOG.warn { "Unknown item type '${dto.type}' for item '${dto.identifier}'" }
      throw ex
    }
  }

  private fun getEquipSlot(dto: ItemYamlDto): EquipmentSlot? {
    val slotName = dto.equipSlot ?: return null

    return try {
      EquipmentSlot.valueOf(slotName.uppercase())
    } catch (ex: IllegalArgumentException) {
      LOG.warn { "Unknown equip slot '$slotName' for item '${dto.identifier}'" }
      throw ex
    }
  }

  companion object {
    private const val ITEMS_RESOURCE = "items.yml"

    private val LOG = KotlinLogging.logger { }
  }
}