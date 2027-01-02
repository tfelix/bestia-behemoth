package net.bestia.zone.boot

import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonProperty
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ai.profile.BestiaJob
import net.bestia.zone.battle.Element
import net.bestia.zone.battle.Size
import net.bestia.zone.battle.status.AttackSpeed
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.bestia.persistence.Bestia
import net.bestia.zone.battle.BestiaKind
import net.bestia.zone.bestia.persistence.BestiaRepository
import net.bestia.zone.bestia.persistence.BestiaSkill
import net.bestia.zone.bestia.persistence.BestiaSkillRepository
import net.bestia.zone.bestia.DefaultAttack
import net.bestia.zone.bestia.GoreStyle
import net.bestia.zone.item.essence.EssenceDefinition
import net.bestia.zone.item.persistence.ItemRepository
import net.bestia.zone.battle.gear.ArmorType
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.equip.EquipmentSlots
import net.bestia.zone.bestia.persistence.LootItem
import net.bestia.zone.skill.persistence.Skill
import net.bestia.zone.skill.persistence.SkillRepository
import net.bestia.worldgen.climate.WeatherKind
import net.bestia.zone.weather.WeatherTaste
import org.springframework.boot.CommandLineRunner
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component

/**
 * Imports the mobs from the YML resources into the database.
 *
 * Runs after [SkillImporterBootRunner], because a species' learnset names skills by identifier.
 */
@Component
@Order(102)
class MobImporterBootRunner(
  private val itemRepository: ItemRepository,
  private val skillRepository: SkillRepository,
  private val bestiaSkillRepository: BestiaSkillRepository,
  bestiaRepository: BestiaRepository,
) : CommandLineRunner,
  YmlImporterBootRunner<MobImporterBootRunner.MobYmlDto, Bestia>(
    "Mob",
    "mob",
    bestiaRepository,
    MobYmlDto::class.java
  ) {
  data class MobYmlDto(
    val id: Long,
    val identifier: String,

    /** The levels a wild individual is rolled between, inclusive. See [Bestia.levelMin]. */
    @JsonProperty("level-min")
    val levelMin: Int,
    @JsonProperty("level-max")
    val levelMax: Int,
    val health: Int,
    val mana: Int,
    val experience: Int,
    val loot: List<Loot>,
    val kind: BestiaKind,
    val gore: GoreStyle,

    /** What comes out of the body, as `#rrggbb`. Without one the client takes the colour of the [gore] style. */
    @JsonProperty("gore-colour")
    val goreColour: String? = null,

    /**
     * English source text for the client's `bestias.csv`, where it is translated. The server never reads it;
     * it is declared only so a mob file with text still imports. See `BestiaDbSyncTask`.
     */
    val name: String,
    val description: String? = null,

    /** The attacks the species learns as it levels, by `skills.yml` identifier. */
    val learnset: List<LearnedAttack> = emptyList(),

    /** An element with its level, `EARTH` or `EARTH_2` for instance. */
    val element: Element = Element.NORMAL,
    val size: Size = Size.MEDIUM,

    @JsonProperty("default-attack")
    val defaultAttack: DefaultAttack = DefaultAttack.MELEE,
    val aspd: Int = AttackSpeed.DEFAULT_SPECIES_ASPD,
    /** See [Bestia.moveSpeed]. */
    @JsonProperty("move-speed")
    val moveSpeed: Float,
    @JsonProperty("attack-power")
    val attackPower: Float = 1f,
    @JsonProperty("status-immunities")
    val statusImmunities: List<StatusEffectId> = emptyList(),
    /** Body weight in kilograms; 0 or absent takes the species size's default, see [bodyWeight]. */
    val weight: Int = 0,

    /**
     * The species' primary attributes. Omit the block and every one of them stays at the flat 10 that was
     * hardcoded in `BestiaEntitySpawner` before this table existed, so an untouched mob keeps behaving
     * exactly as it did.
     */
    val attributes: Attributes = Attributes(),
    val ai: String? = null,

    /** The jobs an owned bestia of this species may take under orders; null when the file names none. */
    val jobs: List<BestiaJob>? = null,
    @JsonProperty("equip-slots")
    val equipSlots: List<String> = emptyList(),
    @JsonProperty("armor-types")
    val armorTypes: List<ArmorType> = emptyList(),

    /** Biome names a wild spawner may place this in; empty means the den's own rules decide alone. */
    val habitat: List<String> = emptyList(),
    @JsonProperty("corrupted-only")
    val corruptedOnly: Boolean = false,
    val boss: Boolean = false,
    @JsonProperty("spawn-weight")
    val spawnWeight: Int = 100,

    /** True to keep this species out of the wild spawner entirely; scripts only. */
    @JsonProperty("event-only")
    val eventOnly: Boolean = false,

    /** True for one of the five world bosses: only its lair or its seal spawns it. */
    @JsonProperty("world-boss")
    val worldBoss: Boolean = false,

    /** True for a species that only rises on battlefields at night. */
    @JsonProperty("battlefield")
    val battlefield: Boolean = false,

    /** True for a species nothing may damage - see `Bestia.nonCombatant`. */
    @JsonProperty("non-combatant")
    val nonCombatant: Boolean = false,

    /** False keeps the species out of the Bestia Compendium - see `Bestia.inCompendium`. */
    val compendium: Boolean = true,

    /** Mean annual temperature window in degrees Celsius, or neither for no preference. */
    @JsonProperty("temperature-min")
    val temperatureMin: Double? = null,
    @JsonProperty("temperature-max")
    val temperatureMax: Double? = null,

    /** Live air temperature window in degrees Celsius that costs no stamina, or neither for a master's. */
    @JsonProperty("comfort-min")
    val comfortMin: Double? = null,
    @JsonProperty("comfort-max")
    val comfortMax: Double? = null,

    /** Weather that speeds or slows this species' rest. Null for a species that does not care. */
    val weather: WeatherTaste? = null,

    val essence: EssenceDefinition? = null
  ) {
    init {
      require(levelMin >= 1 && levelMin <= levelMax) { "$identifier: level-min $levelMin and level-max $levelMax must satisfy 1 <= min <= max" }
      require(aspd in 0..AttackSpeed.aspd(AttackSpeed.MIN_MOTION_MS)) { "$identifier: aspd $aspd is outside 0..190" }
      require(moveSpeed > 0f) { "$identifier: move-speed must be > 0" }
      require(attackPower > 0f) { "$identifier: attack-power must be > 0" }
      require(weight >= 0) { "$identifier: weight $weight must not be negative" }
      require(goreColour == null || COLOUR.matches(goreColour)) { "$identifier: gore-colour $goreColour is not #rrggbb" }
      require(jobs.isNullOrEmpty() || ai != null) { "$identifier: names jobs but no ai profile, so it could follow no orders" }
      requireWindow("temperature", temperatureMin, temperatureMax)
      requireWindow("comfort", comfortMin, comfortMax)
    }

    /**
     * A temperature window, spawn or comfort, is both bounds or neither, and the low one is low.
     *
     * Thrown rather than warned, for [parseHabitat]'s reason: a one-sided window is a designer's typo, and the
     * quiet outcome of accepting one is a species that draws at a penalty everywhere for the rest of the
     * world's life. Half a window carries no meaning worth guessing at.
     */
    private fun requireWindow(key: String, min: Double?, max: Double?) {
      require((min == null) == (max == null)) {
        "Mob '$identifier' sets only one of $key-min/$key-max; set both or neither"
      }

      if (min != null && max != null) {
        require(min <= max) {
          "Mob '$identifier' has $key-min $min above $key-max $max"
        }
      }
    }

    /** The species' body weight in kilograms: its own, or the documented default for its size. */
    @get:JsonIgnore
    val bodyWeight: Int
      get() {
        return if (weight > 0) weight else size.defaultBodyWeightKg(boss)
      }

    /** The blood that stays on the ground has one colour, red, so only a body full of red blood leaves it. */
    @get:JsonIgnore
    val leavesBlood: Boolean
      get() {
        return gore == GoreStyle.FLESH && goreColour == null
      }

    data class LearnedAttack(
      val skill: String,
      val level: Int,
      val active: Boolean = false
    )

    data class Loot(
      @JsonProperty("item")
      val itemIdentifier: String,
      val chance: Int
    )

    /** What each of these does, and why the health/mana pools are not derived from them, is [Bestia.strength]. */
    data class Attributes(
      val strength: Int = 10,
      val intelligence: Int = 10,
      val vitality: Int = 10,
      val dexterity: Int = 10,
      val willpower: Int = 10,
      val agility: Int = 10
    )

    private companion object {
      val COLOUR = Regex("#[0-9a-f]{6}")
    }
  }

  override fun newEntity(dto: MobYmlDto): Bestia {
    warnWithoutJobs(dto)

    val bestia = Bestia(
      id = dto.id,
      identifier = dto.identifier,
      levelMin = dto.levelMin,
      levelMax = dto.levelMax,
      mana = dto.mana,
      health = dto.health,
      kind = dto.kind,
      element = dto.element,
      size = dto.size,
      defaultAttack = dto.defaultAttack,
      aspd = dto.aspd,
      moveSpeed = dto.moveSpeed,
      attackPower = dto.attackPower,
      statusImmunities = dto.statusImmunities.joinToString(","),
      weight = dto.bodyWeight,
      strength = dto.attributes.strength,
      intelligence = dto.attributes.intelligence,
      vitality = dto.attributes.vitality,
      dexterity = dto.attributes.dexterity,
      willpower = dto.attributes.willpower,
      agility = dto.attributes.agility,
      experienceReward = dto.experience,
      aiProfile = dto.ai,
      jobs = jobsOf(dto),
      equipSlotMask = parseEquipSlotMask(dto),
      armorTypeMask = ArmorType.maskOf(dto.armorTypes),
      habitat = parseHabitat(dto),
      corruptedOnly = dto.corruptedOnly,
      boss = dto.boss,
      spawnWeight = dto.spawnWeight,
      eventOnly = dto.eventOnly,
      worldBoss = dto.worldBoss,
      battlefield = dto.battlefield,
      nonCombatant = dto.nonCombatant,
      leavesBlood = dto.leavesBlood,
      inCompendium = dto.compendium,
      temperatureMinCelsius = dto.temperatureMin,
      temperatureMaxCelsius = dto.temperatureMax,
      comfortMinCelsius = dto.comfortMin,
      comfortMaxCelsius = dto.comfortMax,
      weatherLikes = weatherLikesOf(dto),
      weatherDislikes = weatherDislikesOf(dto),
      essence = dto.essence
    )

    createLootItem(bestia, dto)

    return bestia
  }

  /**
   * Copies an edited YML mob over the row that already carries its id.
   *
   * This used to `return false` behind a TODO, and that was invisible for as long as no mob was ever edited.
   * It stopped being invisible the moment the catalogue grew fields the spawner reads: the dev datasource is
   * a persisted MariaDB with `ddl-auto: update`, so Hibernate would add `event_only` and the temperature
   * columns to the existing rows, back-fill them with the type's implicit default, and the importer would
   * leave them there while logging the mob as "not changed". A designer would set `temperature-min` and see
   * absolutely nothing happen, with no message anywhere saying why.
   *
   * The assignments are the whole point. `YmlImporterBootRunner.import` is not transactional, so `entity` is
   * detached and `repository.save` is a merge - there is no dirty checking to fall back on, and returning
   * `true` without writing anything merges a row identical to the one already there. That is the bug
   * `ItemImporterBootRunner` carried.
   *
   * `id` and `identifier` are deliberately untouched: the first is what loot tables, spawners and persisted
   * mobs reference, and the second is the key this row was matched on.
   *
   * The loot table and skills are out of scope. They are `@OneToMany(orphanRemoval = true)` collections, and
   * re-syncing a collection is a different problem from overwriting a scalar - a half-done version that
   * added rows without removing them would be worse than not doing it.
   */
  override fun tryUpdate(dto: MobYmlDto, entity: Bestia): Boolean {
    warnWithoutJobs(dto)

    val habitat = parseHabitat(dto)
    val equipSlotMask = parseEquipSlotMask(dto)
    val armorTypeMask = ArmorType.maskOf(dto.armorTypes)

    val changed = entity.levelMin != dto.levelMin ||
        entity.levelMax != dto.levelMax ||
        entity.health != dto.health ||
        entity.mana != dto.mana ||
        entity.kind != dto.kind ||
        entity.element != dto.element ||
        entity.size != dto.size ||
        entity.defaultAttack != dto.defaultAttack ||
        entity.aspd != dto.aspd ||
        entity.moveSpeed != dto.moveSpeed ||
        entity.attackPower != dto.attackPower ||
        entity.statusImmunities != dto.statusImmunities.joinToString(",") ||
        entity.weight != dto.bodyWeight ||
        entity.strength != dto.attributes.strength ||
        entity.intelligence != dto.attributes.intelligence ||
        entity.vitality != dto.attributes.vitality ||
        entity.dexterity != dto.attributes.dexterity ||
        entity.willpower != dto.attributes.willpower ||
        entity.agility != dto.attributes.agility ||
        entity.experienceReward != dto.experience ||
        entity.aiProfile != dto.ai ||
        entity.jobs != jobsOf(dto) ||
        entity.equipSlotMask != equipSlotMask ||
        entity.armorTypeMask != armorTypeMask ||
        entity.habitat != habitat ||
        entity.corruptedOnly != dto.corruptedOnly ||
        entity.boss != dto.boss ||
        entity.spawnWeight != dto.spawnWeight ||
        entity.eventOnly != dto.eventOnly ||
        entity.worldBoss != dto.worldBoss ||
        entity.battlefield != dto.battlefield ||
        entity.nonCombatant != dto.nonCombatant ||
        entity.leavesBlood != dto.leavesBlood ||
        entity.inCompendium != dto.compendium ||
        entity.temperatureMinCelsius != dto.temperatureMin ||
        entity.temperatureMaxCelsius != dto.temperatureMax ||
        entity.comfortMinCelsius != dto.comfortMin ||
        entity.comfortMaxCelsius != dto.comfortMax ||
        entity.weatherLikes != weatherLikesOf(dto) ||
        entity.weatherDislikes != weatherDislikesOf(dto) ||
        entity.essence != dto.essence

    if (!changed) {
      return false
    }

    entity.levelMin = dto.levelMin
    entity.levelMax = dto.levelMax
    entity.health = dto.health
    entity.mana = dto.mana
    entity.kind = dto.kind
    entity.element = dto.element
    entity.size = dto.size
    entity.defaultAttack = dto.defaultAttack
    entity.aspd = dto.aspd
    entity.moveSpeed = dto.moveSpeed
    entity.attackPower = dto.attackPower
    entity.statusImmunities = dto.statusImmunities.joinToString(",")
    entity.weight = dto.bodyWeight
    entity.strength = dto.attributes.strength
    entity.intelligence = dto.attributes.intelligence
    entity.vitality = dto.attributes.vitality
    entity.dexterity = dto.attributes.dexterity
    entity.willpower = dto.attributes.willpower
    entity.agility = dto.attributes.agility
    entity.experienceReward = dto.experience
    entity.aiProfile = dto.ai
    entity.jobs = jobsOf(dto)
    entity.equipSlotMask = equipSlotMask
    entity.armorTypeMask = armorTypeMask
    entity.habitat = habitat
    entity.corruptedOnly = dto.corruptedOnly
    entity.boss = dto.boss
    entity.spawnWeight = dto.spawnWeight
    entity.eventOnly = dto.eventOnly
    entity.worldBoss = dto.worldBoss
    entity.battlefield = dto.battlefield
    entity.nonCombatant = dto.nonCombatant
    entity.leavesBlood = dto.leavesBlood
    entity.inCompendium = dto.compendium
    entity.temperatureMinCelsius = dto.temperatureMin
    entity.temperatureMaxCelsius = dto.temperatureMax
    entity.comfortMinCelsius = dto.comfortMin
    entity.comfortMaxCelsius = dto.comfortMax
    entity.weatherLikes = weatherLikesOf(dto)
    entity.weatherDislikes = weatherDislikesOf(dto)
    entity.essence = dto.essence

    return true
  }

  private fun jobsOf(dto: MobYmlDto): String {
    return dto.jobs.orEmpty().joinToString(",") { it.name }
  }

  /**
   * A species without `jobs:` can only rest and follow once tamed, and that is almost always a file the exporter
   * has no row for yet. The species nobody tames carry no jobs on purpose and are left out.
   */
  private fun warnWithoutJobs(dto: MobYmlDto) {
    if (dto.jobs == null && dto.identifier !in SPECIES_WITHOUT_JOBS) {
      LOG.warn { "Mob '${dto.identifier}' names no jobs; tamed, it may only rest and follow" }
    }
  }

  /**
   * Validates the habitat names against the generator's own enum and joins them.
   *
   * Validated at import rather than at spawn time, because a typo here would otherwise make a species
   * silently unspawnable - which is the shipped-dead failure one level down, and invisible until somebody
   * notices they have never seen a blob.
   */
  private fun parseHabitat(dto: MobYmlDto): String {
    val names = dto.habitat.map { it.uppercase() }
    for (name in names) {
      if (net.bestia.worldgen.bio.Biome.entries.none { it.name == name }) {
        LOG.error { "Unknown habitat biome '$name' for mob '${dto.identifier}'" }
        throw IllegalArgumentException("Unknown habitat biome '$name' for mob '${dto.identifier}'")
      }
    }
    return names.joinToString(",")
  }

  private fun weatherLikesOf(dto: MobYmlDto): String {
    return namesOf(dto.weather?.likes)
  }

  private fun weatherDislikesOf(dto: MobYmlDto): String {
    return namesOf(dto.weather?.dislikes)
  }

  /** Sorted, because the order of a set of enums differs from one JVM to the next and would look like an edit. */
  private fun namesOf(kinds: Set<WeatherKind>?): String {
    return kinds.orEmpty().sorted().joinToString(",")
  }

  private fun parseEquipSlotMask(dto: MobYmlDto): Int {
    val slots = dto.equipSlots.map { name ->
      try {
        EquipmentSlot.valueOf(name.uppercase())
      } catch (ex: IllegalArgumentException) {
        LOG.error { "Unknown equip slot '$name' for mob '${dto.identifier}'" }
        throw ex
      }
    }

    return EquipmentSlots.maskOf(slots)
  }

  private fun createLootItem(bestia: Bestia, dto: MobYmlDto) {
    dto.loot.forEach { lootItemDto ->
      val item = itemRepository.findByIdentifier(lootItemDto.itemIdentifier)

      if (item != null) {
        bestia.lootTable.add(
          LootItem(
            bestia = bestia,
            item = item,
            dropChance = lootItemDto.chance
          )
        )
      } else {
        LOG.warn { "Loot table item ${lootItemDto.itemIdentifier} was not found in the database, skipping it" }
      }
      lootItemDto.itemIdentifier
    }
  }

  private var loaded: List<MobYmlDto> = emptyList()

  override fun loadYmlItems(): List<MobYmlDto> = super.loadYmlItems().also { loaded = it }

  /**
   * Writes each species' learnset once the species rows exist.
   *
   * Through its own repository rather than through `Bestia.skills`: the entities here are detached, and
   * touching that lazy collection outside a session throws. Doing it here also covers an edited learnset on
   * an existing database, which `tryUpdate` cannot.
   */
  override fun postImport(entities: List<Bestia>) {
    val learnsetByIdentifier = loaded.associate { it.identifier to it.learnset }
    val skillByIdentifier = skillRepository.findAll().associateBy { it.identifier }
    entities.forEach { bestia ->
      syncLearnset(bestia, learnsetByIdentifier[bestia.identifier].orEmpty(), skillByIdentifier)
    }
  }

  /** Replaces the stored learnset of [bestia] when it differs from [wanted]. An unknown skill fails the boot. */
  fun syncLearnset(bestia: Bestia, wanted: List<MobYmlDto.LearnedAttack>, skillByIdentifier: Map<String, Skill>) {
    val skills = wanted.map { attack ->
      val skill = skillByIdentifier[attack.skill]
        ?: throw IllegalArgumentException("Mob '${bestia.identifier}' learns unknown skill '${attack.skill}'")
      BestiaSkill(bestia, skill, attack.level, attack.active)
    }

    val stored = bestiaSkillRepository.findAllByBestiaId(bestia.id)
    if (stored.map { it.key() }.toSet() == skills.map { it.key() }.toSet()) {
      return
    }

    bestiaSkillRepository.deleteAll(stored)
    bestiaSkillRepository.saveAll(skills)
  }

  private fun BestiaSkill.key(): Triple<Long, Int, Boolean> {
    return Triple(skill.id, requiredLevel, active)
  }

  override fun getEntityIdentifier(entity: Bestia): String {
    return entity.identifier
  }

  override fun getYmlIdentifier(dto: MobYmlDto): String {
    return dto.identifier
  }

  override fun getYmlId(dto: MobYmlDto): Long {
    return dto.id
  }

  companion object {
    private val LOG = KotlinLogging.logger { }

    /** Guards, townsfolk and the rift's own creatures: nobody tames them, so they need no jobs. */
    private val SPECIES_WITHOUT_JOBS = setOf(
      "archer_guardian", "melee_guardian", "guild_steward", "townsfolk_commoner", "brigand", "corruption_crystal",
      "rift_crystal", "rift_warden", "void_sovereign", "card_dealer", "wanderer",
    )
  }
}