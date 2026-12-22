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
 * Exports the **per-species facts the client decides things with** from the server's mob config (the
 * YML files under `servers/zone-server/src/main/resources/mob/`) into the Godot client's static bestia DB (the
 * `.tres` files under `clients/godot/src/Game/Bestia/DB/`), the same check/sync split as
 * [SkillDbSyncTask].
 *
 * These are static content, not per-player state, so they are never streamed over the wire - the client
 * reads them from these resources while the server independently enforces the same values from the
 * `bestia` table. Today that is which equipment slots and armor types a species has, so the UI can grey
 * out the rest, whether it is a non-combatant, so a click can mean talking rather than swinging, its kind, and
 * what the Bestia Compendium shows: its habitat, its level range, its body size and weight, its loot and whether
 * it is listed at all, what its essence does in a socket, how it bears the weather, and how its body comes apart.
 *
 * Loot names items by identifier, the client by id, so this task also reads `items.yml` to translate. A loot
 * chance stays in the server's fixed point (10000 is 100%).
 *
 * It also exports a species' **temperament** and **activity cycle**, which the compendium shows and the hover name
 * warns with. The mob YML does not say either itself: it names an AI profile (`ai:`) under
 * `servers/zone-server/src/main/resources/ai/`. A profile that lists `KillEnemy` attacks on sight (HOSTILE), one that
 * lists only `KillAttacker` fights back (DEFENSIVE), and one with neither, or no profile, never fights
 * (PASSIVE) - the same goals the server's AI acts on. The cycle is the profile's `activity_cycle`.
 *
 * A species' **text** lives in the client, because that is where it is translated. The mob YML holds the
 * English source (`name`, `description`) beside the stats, and this task writes it into the `en` column of
 * `bestias.csv` under `BESTIA_<IDENT>` and `BESTIA_<IDENT>_DESC`, the same way [SkillDbSyncTask] feeds
 * `skills.csv`. Other languages are columns added to that CSV by hand and are never touched. The server
 * never reads the text.
 *
 * The mask bit order is `EquipmentSlot`'s declaration order in
 * `servers/zone-server/src/main/kotlin/net/bestia/zone/item/equip/EquipmentSlot.kt`; [SLOT_ORDER] below
 * must stay identical to it, and both must stay identical to `Game/Item/equipment_slot.gd` on the
 * client.
 *
 * Only `bestia_id` and the fields [exportedFields] names are touched. Every other field on a
 * `BestiaResource` is hand-authored client presentation with no server equivalent and is left alone.
 */
abstract class BestiaDbSyncTask : DefaultTask() {

  @get:InputDirectory
  abstract val mobYmlDir: DirectoryProperty

  @get:InputDirectory
  abstract val clientDbDir: DirectoryProperty

  @get:InputFile
  abstract val bestiasCsv: RegularFileProperty

  /** The item catalog, read only to turn a loot entry's item identifier into the item id the client knows. */
  @get:InputFile
  abstract val itemsYml: RegularFileProperty

  /** The AI profile YMLs a mob's `ai:` names, read only to tell which of them hunt on sight. */
  @get:InputDirectory
  abstract val aiProfileDir: DirectoryProperty

  /** If true, patch/create files. If false, only report drift and fail the build on any. */
  @get:Input
  abstract val fix: Property<Boolean>

  private data class MobDto(
    val id: Long,
    val identifier: String,
    @JsonProperty("equip-slots")
    val equipSlots: List<String> = emptyList(),
    @JsonProperty("armor-types")
    val armorTypes: List<String> = emptyList(),
    @JsonProperty("non-combatant")
    val nonCombatant: Boolean = false,
    val habitat: List<String> = emptyList(),
    val compendium: Boolean = true,
    val kind: String,
    /** How the body comes apart at a violent death: the `GoreStyle` of the same name in the client. */
    val gore: String,
    /** `#rrggbb`, or absent for the style's own colour. */
    @JsonProperty("gore-colour")
    val goreColour: String? = null,
    @JsonProperty("level-min")
    val levelMin: Int,
    @JsonProperty("level-max")
    val levelMax: Int,
    val loot: List<LootDto> = emptyList(),
    val name: String,
    val description: String? = null,
    /** The AI profile's identifier. None spawns without AI, which never attacks first. */
    val ai: String? = null,
    /** The jobs an owned bestia of this species may take, so the orders window can grey out the rest. */
    val jobs: List<String> = emptyList(),
    /** SMALL, MEDIUM or BIG; a mob that names none is MEDIUM on the server too. */
    val size: String = "MEDIUM",
    /** Body weight in kilograms. Absent (0) means the default [bodyWeightKg] derives. */
    val weight: Int = 0,
    val boss: Boolean = false,
    val essence: EssenceDto? = null,
    @JsonProperty("comfort-min")
    val comfortMin: Int? = null,
    @JsonProperty("comfort-max")
    val comfortMax: Int? = null,
    val weather: WeatherTasteDto? = null
  ) {
    /**
     * The weight a player is shown: the YML's own, or else the documented default from the size (15 kg SMALL,
     * 60 kg MEDIUM, 250 kg BIG), doubled for a boss. The web client shows the same, see `Bestia.bodyWeightKg`.
     */
    val bodyWeightKg: Int
      get() = if (weight > 0) weight else {
        val bySize = when (size.uppercase()) {
          "SMALL" -> 15
          "BIG" -> 250
          else -> 60
        }
        if (boss) bySize * 2 else bySize
      }

    val nameKey get() = "BESTIA_${identifier.uppercase()}"
    val descriptionKey get() = "${nameKey}_DESC"
    val kindKey get() = "BESTIA_KIND_${kind.uppercase()}"

    /** The English text this mob owns in `bestias.csv`, by key. */
    fun texts(): Map<String, String> = buildMap {
      put(nameKey, name)
      put(descriptionKey, description?.trim() ?: "TODO: describe $identifier")
    }
  }

  private data class LootDto(val item: String, val chance: Int)

  private data class ItemDto(
    val id: Long,
    @JsonProperty("item-db-name")
    val identifier: String
  )

  private data class ItemsFile(val items: List<ItemDto> = emptyList())

  private data class AiGoalDto(val name: String)

  private data class AiProfileDto(
    val identifier: String,
    val goals: List<AiGoalDto> = emptyList(),
    /** `ActivityCycle` on the server, lower case in the YML; absent is CATHEMERAL there too. */
    @JsonProperty("activity_cycle")
    val activityCycle: String = CATHEMERAL
  ) {
    /**
     * Mirrors `BestiaDomain`: only `KillEnemy` attacks what has not hit it, and `KillAttacker` is the goal that
     * answers a hit.
     */
    val temperament: String
      get() = when {
        goals.any { it.name == KILL_ENEMY_GOAL } -> HOSTILE
        goals.any { it.name == KILL_ATTACKER_GOAL } -> DEFENSIVE
        else -> PASSIVE
      }
  }

  /**
   * What this task owns in a `.tres`, keyed by the name Godot spells it with.
   *
   * Written even when the value matches `BestiaResource`'s own default, so "absent" is always drift
   * rather than sometimes meaning agreement.
   */
  /** What Runic Etching binds out of the species, so a tooltip can say what an essence gem does. */
  private data class EssenceDto(
    val group: String,
    val effect: String,
    val target: String? = null,
    val drawback: String? = null
  )

  private data class WeatherTasteDto(
    val likes: List<String> = emptyList(),
    val dislikes: List<String> = emptyList()
  )

  private fun exportedFields(
    mob: MobDto,
    profiles: Map<String, AiProfileDto>,
    itemIds: Map<String, Long>
  ): Map<String, String> = mapOf(
    "name_key" to quoted(mob.nameKey),
    "description_key" to quoted(mob.descriptionKey),
    "kind" to quoted(mob.kind.uppercase()),
    "gore" to quoted(mob.gore.uppercase()),
    "gore_colour" to quoted(mob.goreColour.orEmpty()),
    "equip_slots" to maskOf(mob).toString(),
    "armor_types" to armorTypeMaskOf(mob).toString(),
    "non_combatant" to mob.nonCombatant.toString(),
    "habitat" to quoted(mob.habitat.joinToString(",") { it.uppercase() }),
    "jobs" to quoted(mob.jobs.joinToString(",") { it.uppercase() }),
    "in_compendium" to mob.compendium.toString(),
    "temperament" to quoted(profileOf(mob, profiles)?.temperament ?: PASSIVE),
    "activity_cycle" to quoted((profileOf(mob, profiles)?.activityCycle ?: CATHEMERAL).uppercase()),
    "level_min" to mob.levelMin.toString(),
    "level_max" to mob.levelMax.toString(),
    "loot_item_ids" to packedInts(mob.loot.map { itemIdOf(it, mob, itemIds) }),
    "loot_chances" to packedInts(mob.loot.map { it.chance.toLong() }),
    "size" to quoted(mob.size.uppercase()),
    "weight_kg" to mob.bodyWeightKg.toString(),
    "essence_group" to quoted(mob.essence?.group.orEmpty()),
    "essence_effect" to quoted(mob.essence?.effect.orEmpty()),
    "essence_target" to quoted(mob.essence?.target.orEmpty()),
    "essence_drawback" to quoted(mob.essence?.drawback.orEmpty()),
    "has_comfort_window" to (mob.comfortMin != null).toString(),
    "comfort_min" to (mob.comfortMin ?: 0).toString(),
    "comfort_max" to (mob.comfortMax ?: 0).toString(),
    "weather_likes" to quoted(mob.weather?.likes.orEmpty().joinToString(",")),
    "weather_dislikes" to quoted(mob.weather?.dislikes.orEmpty().joinToString(","))
  )

  private fun itemIdOf(loot: LootDto, mob: MobDto, itemIds: Map<String, Long>): Long =
    itemIds[loot.item]
      ?: throw GradleException("Mob '${mob.identifier}' drops item '${loot.item}', which items.yml does not declare.")

  /** Spelled the way Godot saves a packed array, so a `.tres` saved from the editor is no drift. */
  private fun packedInts(values: List<Long>) = "PackedInt32Array(${values.joinToString(", ")})"

  /** The profile [mob] names, or null for a mob without AI, which never fights and keeps no hours. */
  private fun profileOf(mob: MobDto, profiles: Map<String, AiProfileDto>): AiProfileDto? {
    val ai = mob.ai ?: return null
    return profiles[ai]
      ?: throw GradleException("Mob '${mob.identifier}' names AI profile '$ai', which no ai/*.yml declares. Known: ${profiles.keys.sorted()}")
  }

  private fun quoted(value: String) = "\"$value\""

  @TaskAction
  fun run() {
    val mapper = ObjectMapper(YAMLFactory()).registerKotlinModule()
      .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)

    val ymlFiles = mobYmlDir.get().asFile.listFiles { f -> f.isFile && f.extension == "yml" }?.toList() ?: emptyList()
    val mobs = ymlFiles.map { mapper.readValue(it, MobDto::class.java) }

    val mobById = mobs.associateBy { it.id }

    val itemIds = mapper.readValue(itemsYml.get().asFile, ItemsFile::class.java).items
      .associate { it.identifier to it.id }

    val profileFiles = aiProfileDir.get().asFile.listFiles { f -> f.isFile && f.extension == "yml" }?.toList() ?: emptyList()
    val profiles = profileFiles.map { mapper.readValue(it, AiProfileDto::class.java) }.associateBy { it.identifier }

    val dbDir = clientDbDir.get().asFile
    if (!dbDir.exists()) {
      if (!fix.get()) {
        throw GradleException("Client bestia DB directory ${dbDir.path} does not exist. Run './gradlew syncBestiaDb'.")
      }
      dbDir.mkdirs()
    }

    val tresFiles = dbDir.listFiles { f -> f.isFile && f.extension == "tres" }?.toList() ?: emptyList()

    val bestiaIdPattern = Regex("""^bestia_id\s*=\s*(\d+)""", RegexOption.MULTILINE)

    val fileByBestiaId = mutableMapOf<Long, File>()
    for (file in tresFiles) {
      val id = bestiaIdPattern.find(file.readText())?.groupValues?.get(1)?.toLongOrNull()
      if (id != null) {
        fileByBestiaId[id] = file
      }
    }

    val problems = mutableListOf<String>()
    val shouldFix = fix.get()
    val csvFile = bestiasCsv.get().asFile
    val csv = LocalizationCsv.load(csvFile)
    var csvDirty = false

    for (mob in mobs.sortedBy { it.id }) {
      for ((key, en) in mob.texts()) {
        if (csv.get(key) == en) continue
        if (shouldFix) {
          csvDirty = csv.upsert(key, en) || csvDirty
          logger.lifecycle("BestiaDbSync: synced $key into ${csvFile.name}")
        } else {
          problems += "${csvFile.name}: '$key' en text is missing or stale vs the mob YML (${mob.identifier})"
        }
      }
      // A kind's display name is written once and then belongs to the CSV, like any other translation.
      val kindName = mob.kind.lowercase().replaceFirstChar { it.uppercase() }
      if (csv.get(mob.kindKey) == null) {
        if (shouldFix) {
          csvDirty = csv.upsert(mob.kindKey, kindName) || csvDirty
        } else {
          problems += "${csvFile.name}: kind '${mob.kindKey}' has no row"
        }
      }
    }

    for ((id, mob) in mobById) {
      val expected = exportedFields(mob, profiles, itemIds)
      val file = fileByBestiaId[id]

      if (file == null) {
        if (shouldFix) {
          val newFile = File(dbDir, "${id}_${mob.identifier.lowercase()}.tres")
          newFile.writeText(stubTres(id, expected))
          logger.lifecycle("BestiaDbSync: created ${newFile.name}")
        } else {
          problems += "bestia id=$id (${mob.identifier}) has no matching clients/godot/.../Bestia/DB/*.tres file"
        }
        continue
      }

      var text = file.readText()
      var patched = false

      for ((field, want) in expected) {
        val pattern = fieldPattern(field)
        val current = pattern.find(text)?.groupValues?.get(1)

        if (current == want) {
          continue
        }

        if (shouldFix) {
          text = if (pattern.containsMatchIn(text)) {
            pattern.replace(text) { "$field = $want" }
          } else {
            text.trimEnd('\n') + "\n$field = $want\n"
          }
          patched = true
          logger.lifecycle("BestiaDbSync: patched ${file.name}: $field ${current ?: "<missing>"} -> $want")
        } else {
          problems += "${file.name}: $field=${current ?: "<missing>"} but the mob YML expects $want (id=$id)"
        }
      }

      if (patched) {
        file.writeText(text)
      }
    }

    val knownIds = mobById.keys
    for ((id, file) in fileByBestiaId) {
      if (id !in knownIds) {
        problems += "${file.name}: bestia_id=$id has no corresponding mob YML (orphaned client resource)"
      }
    }

    if (shouldFix && csvDirty) {
      csvFile.writeText(csv.render())
    }

    if (!shouldFix && problems.isNotEmpty()) {
      throw GradleException(
        "Bestia DB drift between the mob YMLs and the client bestia DB:\n" +
          problems.joinToString("\n") { "  - $it" } +
          "\nRun './gradlew syncBestiaDb' to fix automatically."
      )
    }
  }

  private fun maskOf(mob: MobDto): Int {
    return mob.equipSlots.fold(0) { mask, name ->
      val index = SLOT_ORDER.indexOf(name.uppercase())
      if (index < 0) {
        throw GradleException("Unknown equip slot '$name' for mob '${mob.identifier}'. Known: $SLOT_ORDER")
      }
      mask or (1 shl index)
    }
  }

  private fun armorTypeMaskOf(mob: MobDto): Int {
    return mob.armorTypes.fold(0) { mask, name ->
      mask or (1 shl ArmorTypeOrder.ordinalOf(name, "mob '${mob.identifier}'"))
    }
  }

  /** A field's value is the rest of its line: a packed array has spaces in it. */
  private fun fieldPattern(field: String) = Regex("""^$field\s*=\s*(.*?)[ \t]*$""", RegexOption.MULTILINE)

  private fun stubTres(id: Long, fields: Map<String, String>): String {
    val header = """
    [gd_resource type="Resource" script_class="BestiaResource" load_steps=2 format=3]

    [ext_resource type="Script" path="res://Game/Bestia/bestia_resource.gd" id="1_script"]

    [resource]
    script = ExtResource("1_script")
    bestia_id = $id
    """.trimIndent()

    return header + "\n" + fields.entries.joinToString("\n") { "${it.key} = ${it.value}" } + "\n"
  }

  companion object {
    /** The goal name in an AI profile's `goals:` that makes it attack on sight, as `BestiaDomain` spells it. */
    private const val KILL_ENEMY_GOAL = "KillEnemy"

    /** The goal that answers a hit, as `BestiaDomain` spells it. */
    private const val KILL_ATTACKER_GOAL = "KillAttacker"

    /** Temperaments, as `BestiaResource.temperament` spells them. */
    private const val HOSTILE = "HOSTILE"
    private const val DEFENSIVE = "DEFENSIVE"
    private const val PASSIVE = "PASSIVE"

    /** `ActivityCycle`'s default: no fixed rhythm. */
    private const val CATHEMERAL = "CATHEMERAL"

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
