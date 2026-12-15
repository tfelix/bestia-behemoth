import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.TaskAction
import java.io.File

/**
 * Cross-checks (and optionally fixes) the server item catalog (`servers/zone-server/src/main/resources/items.yml`)
 * against the Godot client's Item DB (the `.tres` files under `clients/godot/src/Game/Item/DB/`),
 * the exact check/sync split [SkillDbSyncTask] uses for skills.
 *
 * `item_id`, `type`, `weight`, `level`, `min_level`, `equip_slot`, `armor_type`, `attack_range`, `name_key` and
 * `description_key` are touched - every other field (`icon`, `item_script`, `item_visual`) is hand-authored
 * client presentation with no server equivalent and is left alone. `equip_slot`, `armor_type` and
 * `attack_range` are only checked/patched when set; anything else is fine relying on the resource default of 0
 * ("not equipment", "not armor", "not ranged").
 *
 * A `.tres` saved from the Godot inspector - which is how `icon` gets authored - is rewritten whole,
 * and every property still equal to its script default is dropped. A missing line therefore reads as
 * the resource default rather than as drift, or assigning an icon in the editor would fail the build.
 *
 * `name_key`/`description_key` are derived from `items.yml`'s `item-db-name` identifier
 * (uppercased), not the numeric id - e.g. `jelly` -> `name_key = "JELLY"`,
 * `description_key = "JELLY_DESC"`. This keeps the localization keys stable across id
 * renumbering and readable in `items.csv`.
 *
 * `description_key` points into `clients/godot/src/Localization/items.csv`, a Godot CSV translation
 * source. Whenever `items.yml` declares a `description`, that text is synced into the CSV's `en`
 * column - the *only* column this task ever writes. Name rows (`<IDENTIFIER>`) get a placeholder
 * when missing and are then hand-authored, since the server has no display name for an item.
 *
 * `equip_slot` values are `EquipmentSlot` **ordinals + 1** (0 means "none"), matching
 * `Game/Item/equipment_slot.gd`. See [SLOT_ORDER]. `armor_type` values are `ArmorType` ordinals + 1 the
 * same way, see [ArmorTypeOrder].
 */
abstract class ItemDbSyncTask : DefaultTask() {

  @get:InputFile
  abstract val itemsYml: RegularFileProperty

  @get:InputDirectory
  abstract val clientDbDir: DirectoryProperty

  @get:InputFile
  abstract val itemsCsv: RegularFileProperty

  /** If true, patch/create files. If false, only report drift and fail the build on any. */
  @get:Input
  abstract val fix: Property<Boolean>

  private data class ItemDto(
    val id: Long,
    @JsonProperty("item-db-name")
    val identifier: String,
    val weight: Int,
    @JsonProperty("base-level")
    val level: Int = 1,
    @JsonProperty("min-level")
    val minLevel: Int = 1,
    val type: String,
    @JsonProperty("equip-slot")
    val equipSlot: String? = null,
    @JsonProperty("armor-type")
    val armorType: String? = null,
    @JsonProperty("weapon-type")
    val weaponType: String? = null,
    val tool: String? = null,
    @JsonProperty("card-rules-id")
    val cardRulesId: Int? = null,
    @JsonProperty("card-rarity")
    val cardRarity: String? = null,
    @JsonProperty("card-species")
    val cardSpecies: String? = null,
    @JsonProperty("attack-range")
    val attackRange: Int = 0,
    val description: String? = null,
    val effect: String? = null,
    val drawback: String? = null
  )

  private data class ItemsFile(val items: List<ItemDto> = emptyList())

  private data class Expected(
    val identifier: String,
    val weight: Int,
    val level: Int,
    val minLevel: Int,
    val type: Int,
    val equipSlot: Int,
    val armorType: Int,
    val weaponType: String?,
    val toolKind: String?,
    val cardRulesId: Int?,
    val cardRarity: String?,
    val cardSpecies: String?,
    val attackRange: Int,
    val description: String?,
    val effect: String?,
    val drawback: String?
  )

  @TaskAction
  fun run() {
    val mapper = ObjectMapper(YAMLFactory()).registerKotlinModule()
      .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)

    val items = mapper.readValue(itemsYml.get().asFile, ItemsFile::class.java).items

    val expectedById = items.associate { item ->
      item.id to Expected(
        identifier = item.identifier,
        weight = item.weight,
        level = item.level,
        minLevel = item.minLevel,
        type = typeOrdinalOf(item),
        equipSlot = equipSlotValueOf(item),
        armorType = armorTypeValueOf(item),
        weaponType = item.weaponType,
        toolKind = item.tool,
        cardRulesId = item.cardRulesId,
        cardRarity = item.cardRarity,
        cardSpecies = item.cardSpecies,
        attackRange = item.attackRange,
        description = item.description?.trim()?.takeIf { it.isNotEmpty() },
        effect = item.effect?.trim()?.takeIf { it.isNotEmpty() },
        drawback = item.drawback?.trim()?.takeIf { it.isNotEmpty() }
      )
    }

    val dbDir = clientDbDir.get().asFile
    val tresFiles = dbDir.listFiles { f -> f.isFile && f.extension == "tres" }?.toList() ?: emptyList()

    // Anchored to line start: a bare `type = ...` would otherwise also match the `type="Resource"`
    // in the gd_resource/ext_resource header lines.
    val itemIdPattern = Regex("""^item_id\s*=\s*(\d+)""", RegexOption.MULTILINE)
    val weightPattern = Regex("""^weight\s*=\s*(\d+)""", RegexOption.MULTILINE)
    val levelPattern = Regex("""^level\s*=\s*(\d+)""", RegexOption.MULTILINE)
    val minLevelPattern = Regex("""^min_level\s*=\s*(\d+)""", RegexOption.MULTILINE)
    val typePattern = Regex("""^type\s*=\s*(\d+)""", RegexOption.MULTILINE)
    val equipSlotPattern = Regex("""^equip_slot\s*=\s*(\d+)""", RegexOption.MULTILINE)
    val armorTypePattern = Regex("""^armor_type\s*=\s*(\d+)""", RegexOption.MULTILINE)
    val weaponTypePattern = Regex("""^weapon_type\s*=\s*"([^"]*)"""", RegexOption.MULTILINE)
    val toolKindPattern = Regex("""^tool_kind\s*=\s*"([^"]*)"""", RegexOption.MULTILINE)
    val cardRulesIdPattern = Regex("""^card_rules_id\s*=\s*(\d+)""", RegexOption.MULTILINE)
    val cardRarityPattern = Regex("""^card_rarity\s*=\s*"([^"]*)"""", RegexOption.MULTILINE)
    val cardSpeciesPattern = Regex("""^card_species\s*=\s*"([^"]*)"""", RegexOption.MULTILINE)
    val attackRangePattern = Regex("""^attack_range\s*=\s*(\d+)""", RegexOption.MULTILINE)
    val nameKeyPattern = Regex("""^name_key\s*=\s*"([^"]*)"""", RegexOption.MULTILINE)
    val descriptionKeyPattern = Regex("""^description_key\s*=\s*"([^"]*)"""", RegexOption.MULTILINE)

    val fileByItemId = mutableMapOf<Long, File>()
    for (file in tresFiles) {
      val id = itemIdPattern.find(file.readText())?.groupValues?.get(1)?.toLongOrNull()
      if (id != null) {
        fileByItemId[id] = file
      }
    }

    val problems = mutableListOf<String>()
    val shouldFix = fix.get()
    val csv = LocalizationCsv.load(itemsCsv.get().asFile)
    var csvDirty = false

    for ((id, expected) in expectedById) {
      val file = fileByItemId[id]
      val nameKey = expected.identifier.uppercase()
      val descriptionKey = "${expected.identifier.uppercase()}_DESC"

      if (file == null) {
        if (shouldFix) {
          val newFile = File(dbDir, "${id}_${expected.identifier.lowercase()}.tres")
          newFile.writeText(stubTres(id, expected, nameKey, descriptionKey))
          csvDirty = csv.upsertIfAbsent(nameKey, expected.identifier.replace('_', ' ')) || csvDirty
          csvDirty = if (expected.description != null) {
            csv.upsert(descriptionKey, expected.description) || csvDirty
          } else {
            csv.upsertIfAbsent(descriptionKey, "TODO: describe ${expected.identifier}") || csvDirty
          }
          logger.lifecycle("ItemDbSync: created stub ${newFile.name} - fill in icon/item_visual, translate $nameKey/$descriptionKey in items.csv")
        } else {
          problems += "item id=$id (${expected.identifier}) has no matching clients/godot/.../Item/DB/*.tres file"
        }
        continue
      }

      patchNumericField(file, "weight", weightPattern, expected.weight, DEFAULT_WEIGHT, id, shouldFix, problems)
      patchNumericField(file, "type", typePattern, expected.type, DEFAULT_TYPE, id, shouldFix, problems)
      patchNumericField(file, "level", levelPattern, expected.level, DEFAULT_LEVEL, id, shouldFix, problems)
      patchNumericField(file, "min_level", minLevelPattern, expected.minLevel, DEFAULT_LEVEL, id, shouldFix, problems)

      // Only equipment needs the line at all; a usable/etc item is fine relying on the default 0.
      if (expected.equipSlot != DEFAULT_EQUIP_SLOT) {
        patchNumericField(
          file, "equip_slot", equipSlotPattern, expected.equipSlot, DEFAULT_EQUIP_SLOT, id, shouldFix, problems
        )
      }
      if (expected.armorType != DEFAULT_ARMOR_TYPE) {
        patchNumericField(
          file, "armor_type", armorTypePattern, expected.armorType, DEFAULT_ARMOR_TYPE, id, shouldFix, problems
        )
      }
      if (expected.weaponType != null) {
        patchStringField(file, "weapon_type", weaponTypePattern, expected.weaponType, id, shouldFix, problems)
      }
      if (expected.toolKind != null) {
        patchStringField(file, "tool_kind", toolKindPattern, expected.toolKind, id, shouldFix, problems)
      }
      if (expected.cardRulesId != null) {
        patchNumericField(
          file, "card_rules_id", cardRulesIdPattern, expected.cardRulesId, DEFAULT_CARD_RULES_ID, id, shouldFix, problems
        )
      }
      if (expected.cardRarity != null) {
        patchStringField(file, "card_rarity", cardRarityPattern, expected.cardRarity, id, shouldFix, problems)
      }
      if (expected.cardSpecies != null) {
        patchStringField(file, "card_species", cardSpeciesPattern, expected.cardSpecies, id, shouldFix, problems)
      }
      if (expected.attackRange != DEFAULT_ATTACK_RANGE) {
        patchNumericField(
          file, "attack_range", attackRangePattern, expected.attackRange, DEFAULT_ATTACK_RANGE, id, shouldFix, problems
        )
      }

      // name_key/description_key are derived from the identifier, not hand-authored - keep them in
      // sync too, and carry over any existing translations if the key itself changes (e.g. after a
      // rename in items.yml, or migrating off the old ITEM_<id>_NAME/DESC scheme).
      val oldNameKey = patchStringField(file, "name_key", nameKeyPattern, nameKey, id, shouldFix, problems)
      if (shouldFix && oldNameKey != null && oldNameKey != nameKey) {
        csvDirty = csv.renameKey(oldNameKey, nameKey) || csvDirty
      }
      val oldDescriptionKey = patchStringField(file, "description_key", descriptionKeyPattern, descriptionKey, id, shouldFix, problems)
      if (shouldFix && oldDescriptionKey != null && oldDescriptionKey != descriptionKey) {
        csvDirty = csv.renameKey(oldDescriptionKey, descriptionKey) || csvDirty
      }

      // The English text is only server-sourced (and thus only checked/patched here) once items.yml
      // actually declares a description - until then it's hand-authored straight in items.csv.
      if (expected.description != null && csv.get(descriptionKey) != expected.description) {
        if (shouldFix) {
          csvDirty = csv.upsert(descriptionKey, expected.description) || csvDirty
          logger.lifecycle("ItemDbSync: synced $descriptionKey English text from items.yml into items.csv")
        } else {
          problems += "items.csv: '$descriptionKey' en text is missing/stale vs items.yml description (id=$id)"
        }
      }

      // A special item's effect and a cursed one's drawback: the client shows the rows when they exist.
      for ((suffix, text) in listOf("_EFFECT" to expected.effect, "_DRAWBACK" to expected.drawback)) {
        val key = nameKey + suffix
        if (text == null || csv.get(key) == text) continue
        if (shouldFix) {
          csvDirty = csv.upsert(key, text) || csvDirty
          logger.lifecycle("ItemDbSync: synced $key English text from items.yml into items.csv")
        } else {
          problems += "items.csv: '$key' en text is missing/stale vs items.yml (id=$id)"
        }
      }
    }

    val knownIds = expectedById.keys
    for ((id, file) in fileByItemId) {
      if (id !in knownIds) {
        problems += "${file.name}: item_id=$id has no corresponding entry in items.yml (orphaned client resource)"
      }
    }

    if (shouldFix && csvDirty) {
      itemsCsv.get().asFile.writeText(csv.render())
    }

    if (!shouldFix && problems.isNotEmpty()) {
      throw GradleException(
        "Item DB drift between items.yml and the client Item DB (.tres + items.csv):\n" +
          problems.joinToString("\n") { "  - $it" } +
          "\nRun './gradlew syncItemDb' to fix automatically."
      )
    }
  }

  private fun patchNumericField(
    file: File,
    name: String,
    pattern: Regex,
    expected: Int,
    resourceDefault: Int,
    id: Long,
    shouldFix: Boolean,
    problems: MutableList<String>
  ) {
    val text = file.readText()
    val current = pattern.find(text)?.groupValues?.get(1)?.toIntOrNull() ?: resourceDefault
    if (current == expected) return

    if (shouldFix) {
      val newText = if (pattern.containsMatchIn(text)) {
        pattern.replace(text) { "$name = $expected" }
      } else {
        text.trimEnd('\n') + "\n$name = $expected\n"
      }
      file.writeText(newText)
      logger.lifecycle("ItemDbSync: patched ${file.name}: $name $current -> $expected")
    } else {
      problems += "${file.name}: $name=$current but items.yml expects $expected (id=$id)"
    }
  }

  /** Same idea as [patchNumericField], for a quoted string field. Returns the previous value
   *  (or null if the field was missing/already correct/not fixed), so callers can migrate
   *  anything keyed off the old value (e.g. renaming a CSV row). */
  private fun patchStringField(
    file: File,
    name: String,
    pattern: Regex,
    expected: String,
    id: Long,
    shouldFix: Boolean,
    problems: MutableList<String>
  ): String? {
    val text = file.readText()
    val current = pattern.find(text)?.groupValues?.get(1)
    if (current == expected) return null

    if (shouldFix) {
      val newText = if (pattern.containsMatchIn(text)) {
        pattern.replace(text) { "$name = \"$expected\"" }
      } else {
        text.trimEnd('\n') + "\n$name = \"$expected\"\n"
      }
      file.writeText(newText)
      logger.lifecycle("ItemDbSync: patched ${file.name}: $name ${current ?: "<missing>"} -> $expected")
      return current
    } else {
      problems += "${file.name}: $name=${current ?: "<missing>"} but items.yml expects $expected (id=$id)"
      return null
    }
  }

  private fun typeOrdinalOf(item: ItemDto): Int {
    val index = TYPE_ORDER.indexOf(item.type.uppercase())
    if (index < 0) {
      throw GradleException("Unknown item type '${item.type}' for item '${item.identifier}'. Known: $TYPE_ORDER")
    }
    return index
  }

  /** 0 means "not equipment"; everything else is the [SLOT_ORDER] index + 1. */
  private fun equipSlotValueOf(item: ItemDto): Int {
    val name = item.equipSlot ?: return 0
    val index = SLOT_ORDER.indexOf(name.uppercase())
    if (index < 0) {
      throw GradleException("Unknown equip slot '$name' for item '${item.identifier}'. Known: $SLOT_ORDER")
    }
    return index + 1
  }

  /** 0 means "not armor"; everything else is the [ArmorTypeOrder] ordinal + 1. */
  private fun armorTypeValueOf(item: ItemDto): Int {
    val name = item.armorType ?: return DEFAULT_ARMOR_TYPE
    return ArmorTypeOrder.ordinalOf(name, "item '${item.identifier}'") + 1
  }

  private fun stubTres(id: Long, expected: Expected, nameKey: String, descriptionKey: String): String {
    // Omitted when they equal the resource default, both to match what a Godot save leaves behind and
    // because the checks above read a missing line as that default.
    val weightLine = if (expected.weight != DEFAULT_WEIGHT) "\nweight = ${expected.weight}" else ""
    val levelLine = if (expected.level != DEFAULT_LEVEL) "\nlevel = ${expected.level}" else ""
    val minLevelLine = if (expected.minLevel != DEFAULT_LEVEL) "\nmin_level = ${expected.minLevel}" else ""
    val typeLine = if (expected.type != DEFAULT_TYPE) "\ntype = ${expected.type}" else ""
    val equipSlotLine =
      if (expected.equipSlot != DEFAULT_EQUIP_SLOT) "\nequip_slot = ${expected.equipSlot}" else ""
    val armorTypeLine =
      if (expected.armorType != DEFAULT_ARMOR_TYPE) "\narmor_type = ${expected.armorType}" else ""
    val weaponTypeLine = if (expected.weaponType != null) "\nweapon_type = \"${expected.weaponType}\"" else ""
    val toolKindLine = if (expected.toolKind != null) "\ntool_kind = \"${expected.toolKind}\"" else ""
    val cardRulesIdLine = if (expected.cardRulesId != null) "\ncard_rules_id = ${expected.cardRulesId}" else ""
    val cardRarityLine = if (expected.cardRarity != null) "\ncard_rarity = \"${expected.cardRarity}\"" else ""
    val cardSpeciesLine = if (expected.cardSpecies != null) "\ncard_species = \"${expected.cardSpecies}\"" else ""
    val attackRangeLine =
      if (expected.attackRange != DEFAULT_ATTACK_RANGE) "\nattack_range = ${expected.attackRange}" else ""
    return """
    [gd_resource type="Resource" script_class="ItemResource" load_steps=2 format=3]

    [ext_resource type="Script" path="res://Game/Item/item_resource.gd" id="1_script"]

    [resource]
    script = ExtResource("1_script")
    item_id = $id
    name_key = "$nameKey"
    description_key = "$descriptionKey"
    """.trimIndent() + weightLine + levelLine + minLevelLine + typeLine + equipSlotLine + armorTypeLine + weaponTypeLine + toolKindLine + cardRulesIdLine + cardRarityLine + cardSpeciesLine +
      attackRangeLine + "\n"
  }

  companion object {
    /** Mirror the `@export` defaults in `item_resource.gd`. */
    private const val DEFAULT_WEIGHT = 0
    private const val DEFAULT_LEVEL = 1
    private const val DEFAULT_TYPE = 0
    private const val DEFAULT_EQUIP_SLOT = 0
    private const val DEFAULT_ARMOR_TYPE = 0
    private const val DEFAULT_ATTACK_RANGE = 0
    private const val DEFAULT_CARD_RULES_ID = 0

    /** Must mirror `net.bestia.zone.item.Item.ItemType` and `ItemResource.ItemType`. */
    private val TYPE_ORDER = listOf("USABLE", "EQUIP", "ETC", "AMMO")

    /** Must mirror `net.bestia.zone.item.equip.EquipmentSlot`'s declaration order exactly. */
    private val SLOT_ORDER = listOf(
      "HEAD_UPPER",
      "HEAD_MID",
      "ARMOR",
      "GARMENT",
      "FOOTGEAR",
      "RIGHT_HAND",
      "LEFT_HAND",
      "ACCESSORY_1",
      "ACCESSORY_2",
      "LIGHT_SOURCE"
    )
  }
}
