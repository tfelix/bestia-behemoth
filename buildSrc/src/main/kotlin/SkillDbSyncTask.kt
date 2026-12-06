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
 * Cross-checks (and optionally fixes) skill ids/max levels/descriptions/target types between the
 * server's skill config (`skills.yml` + `master_skill_tree.yml` + `guild_skill_tree.yml`) and the Godot client's Attack DB
 * (`*.tres` files under `bestia-client/src/Game/Attack/DB/`). See
 * `.claude/skills/skill-system/SKILL.md` for the full relationship between these files.
 *
 * Only `skill_id`/`max_level`/`description_key`/`target_type`/`aoe_radius`/`cast_time`/`mana_cost`/`cooldown`/
 * `skill_range`/`element`/`tree`/`sub_tree`/`is_passive`/`prerequisite_ids`/`prerequisite_levels` are touched on a
 * `.tres` file - `icon` and `name` are hand-authored client presentation and left alone. A new stub takes its name from
 * `skills.yml` when it has one. A bestia skill ([BESTIA_SKILL_IDS]) is generated from the docs' Attack List, so its
 * name is kept in step too. `aoe_radius` is only checked/patched when `target_type` is `AOE_GROUND` - non-AOE skills never need the line at
 * all. `cast_time` is likewise only checked/patched for skills that declare a non-zero `castTime` server-side, or whose
 * resource still names one; an instant-cast skill never needs the line.
 *
 * A `.tres` saved from the Godot inspector - which is how `icon` gets authored - is rewritten whole,
 * and every property still equal to its script default is dropped. A missing line therefore reads as
 * the resource default rather than as drift, or assigning an icon in the editor would fail the build.
 *
 * `description_key` points into `bestia-client/src/Localization/skills.csv`, a Godot CSV
 * translation source (same mechanism as `items.csv`). Whenever `skills.yml` declares a
 * `description` for a skill, this task also syncs that text into the CSV's `en` column, and the resource's `name` into
 * `SKILL_<id>_NAME` - `en` is the *only* column it ever writes. Every other language column is hand-translated, and a
 * key with an empty cell in any of them is reported, so no skill ships untranslated.
 */
abstract class SkillDbSyncTask : DefaultTask() {

  private companion object {
    /** Mirrors the `@export` defaults in `attack_resource.gd`. */
    const val DEFAULT_MAX_LEVEL = 1
    /** Master skills are below 1000, guild skills 1000-1499, Order skills 1500-1999, and every bestia skill from 2000 up. */
    val BESTIA_SKILL_IDS = 2000L..Long.MAX_VALUE
    const val BESTIA_MAX_SKILL_LEVEL = 10
    const val DEFAULT_TARGET_TYPE = "GROUND"
    const val DEFAULT_IS_PASSIVE = false
    const val GUILD_TREE = "GUILD"
    const val DEFAULT_ELEMENT = "NORMAL"
  }

  @get:InputFile
  abstract val skillsYml: RegularFileProperty

  @get:InputFile
  abstract val masterSkillTreeYml: RegularFileProperty

  @get:InputFile
  abstract val guildSkillTreeYml: RegularFileProperty

  @get:InputDirectory
  abstract val clientDbDir: DirectoryProperty

  @get:InputFile
  abstract val skillsCsv: RegularFileProperty

  /** If true, patch/create files. If false, only report drift and fail the build on any. */
  @get:Input
  abstract val fix: Property<Boolean>

  private data class SkillDto(
    val id: Long,
    val identifier: String,
    val description: String? = null,
    val script: String? = null,
    val targetType: String,
    val aoeRadius: Double? = null,
    val castTime: Double = 0.0,
    val name: String? = null,
    val manaCost: Int = 0,
    val cooldown: Double = 0.0,
    val range: Int = 0,
    val element: String? = null
  )
  private data class SkillsFile(val skills: List<SkillDto> = emptyList())
  private data class PrerequisiteDto(val skill: String, val level: Int)
  private data class TreeNodeDto(
    val skill: String,
    val maxLevel: Int,
    val tree: String? = null,
    val subTree: String? = null,
    val prerequisites: List<PrerequisiteDto> = emptyList()
  )
  private data class TreeFile(val skills: List<TreeNodeDto> = emptyList())
  private data class Expected(
    val identifier: String,
    val maxLevel: Int,
    val description: String?,
    val targetType: String,
    val aoeRadius: Double?,
    val castTime: Double,

    /**
     * The tree/sub-tree the Skills window groups this skill under. Empty for a skill outside the
     * master tree entirely (a bestia or item-taught one), which the client shows in its own tab.
     */
    val tree: String,
    val subTree: String,

    /**
     * Whether the client must hide every way to activate this skill. Derived from whether `skills.yml` gives
     * it a `script`, which is the server's own definition of castable - there is no `type` field to read, and
     * a skill with no script has nothing to run if it were cast. See
     * `net.bestia.zone.battle.skill.SkillStrategyFactory.isCastable`.
     *
     * The build cannot see Spring beans, so a script name with no bean behind it still reads as castable here
     * while the server refuses the cast. That is the unimplemented-skill case, and `SkillScriptBootValidator`
     * is what reports it.
     */
    val isPassive: Boolean,

    /**
     * The skill ids this one needs, each at the level at the same index of [prerequisiteLevels], so the Skills
     * window can draw the tree's lines and name what is missing. Empty outside the master tree: the guild tree
     * sends its own prerequisites over the wire.
     */
    val prerequisiteIds: List<Long>,
    val prerequisiteLevels: List<Int>,

    /** For a new stub, and for a generated bestia skill; any other `.tres` keeps the name the client gave it. */
    val name: String,

    /**
     * The fixed numbers the Skills window shows beside the description, so the description never repeats them.
     * Kept in step for every skill: a client value that differs from the server's is a wrong number on screen.
     */
    val manaCost: Int,
    val cooldown: Double,
    val range: Int,
    val element: String
  )

  @TaskAction
  fun run() {
    val mapper = ObjectMapper(YAMLFactory()).registerKotlinModule()
      .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)

    val skills = mapper.readValue(skillsYml.get().asFile, SkillsFile::class.java).skills
    val tree = mapper.readValue(masterSkillTreeYml.get().asFile, TreeFile::class.java).skills
    // A guild node is grouped under GUILD, which the master's Skills window never lists. Its prerequisites
    // reach the client over the wire with the guild's levels, so none are written into its resource.
    val guildTree = mapper.readValue(guildSkillTreeYml.get().asFile, TreeFile::class.java).skills
      .map { it.copy(tree = GUILD_TREE, prerequisites = emptyList()) }
    val nodeByIdentifier = (tree + guildTree).associateBy { it.skill }
    val idByIdentifier = skills.associate { it.identifier to it.id }

    val expectedById = skills.associate { skill ->
      // A skill absent from both trees is not investable. A bestia knows its skills at up to level 10 (the level
      // it learned them at), any other such skill is single-rank client-side.
      val node = nodeByIdentifier[skill.identifier]
      val untreedMaxLevel = if (skill.id in BESTIA_SKILL_IDS) BESTIA_MAX_SKILL_LEVEL else 1

      skill.id to Expected(
        skill.identifier,
        node?.maxLevel ?: untreedMaxLevel,
        skill.description?.trim()?.takeIf { it.isNotEmpty() },
        skill.targetType,
        skill.aoeRadius,
        skill.castTime,
        node?.tree.orEmpty(),
        node?.subTree.orEmpty(),
        skill.script == null,
        node?.prerequisites.orEmpty().map { prerequisite ->
          idByIdentifier[prerequisite.skill] ?: throw GradleException(
            "master_skill_tree.yml: ${skill.identifier} requires ${prerequisite.skill}, which skills.yml does not define"
          )
        },
        node?.prerequisites.orEmpty().map { it.level },
        skill.name ?: skill.identifier,
        skill.manaCost,
        skill.cooldown,
        skill.range,
        skill.element ?: DEFAULT_ELEMENT
      )
    }

    val dbDir = clientDbDir.get().asFile
    val tresFiles = dbDir.listFiles { f -> f.isFile && f.extension == "tres" }?.toList() ?: emptyList()

    val skillIdPattern = Regex("""skill_id\s*=\s*(\d+)""")
    val maxLevelPattern = Regex("""max_level\s*=\s*(\d+)""")
    val descriptionKeyPattern = Regex("description_key\\s*=\\s*\"([^\"]*)\"")
    val targetTypePattern = Regex("target_type\\s*=\\s*\"([^\"]*)\"")
    val aoeRadiusPattern = Regex("""aoe_radius\s*=\s*([\d.]+)""")
    val castTimePattern = Regex("""cast_time\s*=\s*([\d.]+)""")
    // Anchored: unanchored, `tree = "..."` also matches inside a `sub_tree` line, and the patch below
    // would then rewrite sub_tree's value.
    val treePattern = Regex("^tree\\s*=\\s*\"([^\"]*)\"", RegexOption.MULTILINE)
    val subTreePattern = Regex("^sub_tree\\s*=\\s*\"([^\"]*)\"", RegexOption.MULTILINE)
    val isPassivePattern = Regex("""is_passive\s*=\s*(true|false)""")
    // The whole line, newline included, so an empty expected list can remove it.
    val prerequisiteIdsPattern = Regex("^prerequisite_ids\\s*=\\s*PackedInt32Array\\(([^)]*)\\)\\R?", RegexOption.MULTILINE)
    val prerequisiteLevelsPattern =
      Regex("^prerequisite_levels\\s*=\\s*PackedInt32Array\\(([^)]*)\\)\\R?", RegexOption.MULTILINE)
    val namePattern = Regex("^name\\s*=\\s*(\"[^\"]*\")", RegexOption.MULTILINE)
    val iconPattern = Regex("^icon\\s*=", RegexOption.MULTILINE)

    val fileBySkillId = mutableMapOf<Long, File>()
    for (file in tresFiles) {
      val id = skillIdPattern.find(file.readText())?.groupValues?.get(1)?.toLongOrNull()
      if (id != null) {
        fileBySkillId[id] = file
      }
    }

    val problems = mutableListOf<String>()
    val shouldFix = fix.get()
    val csv = LocalizationCsv.load(skillsCsv.get().asFile)
    var csvDirty = false

    for ((id, expected) in expectedById) {
      val file = fileBySkillId[id]
      val descriptionKey = "SKILL_${id}_DESC"

      if (file == null) {
        if (shouldFix) {
          val newFile = File(dbDir, "${id}_${expected.identifier.lowercase()}.tres")
          newFile.writeText(stubTres(id, expected, descriptionKey))
          csvDirty = csv.upsertIfAbsent("SKILL_${id}_NAME", expected.name) || csvDirty
          if (expected.description != null) {
            csvDirty = csv.upsert(descriptionKey, expected.description) || csvDirty
          } else {
            csvDirty = csv.upsertIfAbsent(descriptionKey, "TODO: describe ${expected.identifier}") || csvDirty
          }
          logger.lifecycle("SkillDbSync: created stub ${newFile.name} - fill in icon/name/mana_cost/cooldown, translate $descriptionKey in skills.csv")
        } else {
          problems += "skill id=$id (${expected.identifier}) has no matching bestia-client/.../DB/*.tres file"
        }
        continue
      }

      val text = file.readText()
      val currentMaxLevel = maxLevelPattern.find(text)?.groupValues?.get(1)?.toIntOrNull()
        ?: DEFAULT_MAX_LEVEL
      val currentDescriptionKey = descriptionKeyPattern.find(text)?.groupValues?.get(1)

      if (currentMaxLevel != expected.maxLevel) {
        if (shouldFix) {
          // Append rather than replace when the line is absent - Regex.replace would no-op and the
          // drift would survive the fix.
          val newMaxLevelText = if (maxLevelPattern.containsMatchIn(text)) {
            maxLevelPattern.replace(text) { "max_level = ${expected.maxLevel}" }
          } else {
            text.trimEnd('\n') + "\nmax_level = ${expected.maxLevel}\n"
          }
          file.writeText(newMaxLevelText)
          logger.lifecycle("SkillDbSync: patched ${file.name}: max_level $currentMaxLevel -> ${expected.maxLevel}")
        } else {
          problems += "${file.name}: max_level=$currentMaxLevel but skills.yml/master_skill_tree.yml expect ${expected.maxLevel} (id=$id)"
        }
      }

      if (currentDescriptionKey != descriptionKey) {
        if (shouldFix) {
          val patched = file.readText()
          val newText = if (descriptionKeyPattern.containsMatchIn(patched)) {
            descriptionKeyPattern.replace(patched) { "description_key = \"$descriptionKey\"" }
          } else {
            patched.trimEnd('\n') + "\ndescription_key = \"$descriptionKey\"\n"
          }
          file.writeText(newText)
          logger.lifecycle("SkillDbSync: patched ${file.name}: description_key ${currentDescriptionKey ?: "<missing>"} -> $descriptionKey")
        } else {
          problems += "${file.name}: description_key=${currentDescriptionKey ?: "<missing>"} but expected $descriptionKey (id=$id)"
        }
      }

      val currentTargetType = targetTypePattern.find(text)?.groupValues?.get(1) ?: DEFAULT_TARGET_TYPE

      if (currentTargetType != expected.targetType) {
        if (shouldFix) {
          val patched = file.readText()
          val newText = if (targetTypePattern.containsMatchIn(patched)) {
            targetTypePattern.replace(patched) { "target_type = \"${expected.targetType}\"" }
          } else {
            patched.trimEnd('\n') + "\ntarget_type = \"${expected.targetType}\"\n"
          }
          file.writeText(newText)
          logger.lifecycle("SkillDbSync: patched ${file.name}: target_type $currentTargetType -> ${expected.targetType}")
        } else {
          problems += "${file.name}: target_type=$currentTargetType but expected ${expected.targetType} (id=$id)"
        }
      }

      // aoe_radius is only meaningful (and thus only checked/patched) for AOE_GROUND skills - every
      // other target type never needs the line at all.
      if (expected.targetType == "AOE_GROUND") {
        val currentText = file.readText()
        val currentAoeRadius = aoeRadiusPattern.find(currentText)?.groupValues?.get(1)?.toDoubleOrNull()

        if (currentAoeRadius != expected.aoeRadius) {
          if (shouldFix) {
            val newText = if (aoeRadiusPattern.containsMatchIn(currentText)) {
              aoeRadiusPattern.replace(currentText) { "aoe_radius = ${expected.aoeRadius}" }
            } else {
              currentText.trimEnd('\n') + "\naoe_radius = ${expected.aoeRadius}\n"
            }
            file.writeText(newText)
            logger.lifecycle("SkillDbSync: patched ${file.name}: aoe_radius $currentAoeRadius -> ${expected.aoeRadius}")
          } else {
            problems += "${file.name}: aoe_radius=$currentAoeRadius but skills.yml expects ${expected.aoeRadius} (id=$id)"
          }
        }
      }

      // cast_time only needs to exist client-side for skills that actually channel; an instant skill
      // is fine relying on the resource default of 0.0.
      if (expected.castTime > 0.0 || castTimePattern.containsMatchIn(file.readText())) {
        val currentText = file.readText()
        val currentCastTime = castTimePattern.find(currentText)?.groupValues?.get(1)?.toDoubleOrNull()

        if (currentCastTime != expected.castTime) {
          if (shouldFix) {
            val newText = if (castTimePattern.containsMatchIn(currentText)) {
              castTimePattern.replace(currentText) { "cast_time = ${expected.castTime}" }
            } else {
              currentText.trimEnd('\n') + "\ncast_time = ${expected.castTime}\n"
            }
            file.writeText(newText)
            logger.lifecycle("SkillDbSync: patched ${file.name}: cast_time $currentCastTime -> ${expected.castTime}")
          } else {
            problems += "${file.name}: cast_time=$currentCastTime but skills.yml expects ${expected.castTime} (id=$id)"
          }
        }
      }

      if (id in BESTIA_SKILL_IDS) {
        syncLine(file, id, "name", "\"${expected.name}\"", default = null, shouldFix, problems)
      }
      // Only where skills.yml names one: a cooldown or mana cost that lives in code (a guild skill's
      // cooldownSeconds, a script's costOf) is set by hand on the resource.
      if (expected.manaCost > 0) {
        syncLine(file, id, "mana_cost", expected.manaCost.toString(), default = "0", shouldFix, problems)
      }
      if (expected.cooldown > 0.0) {
        syncLine(file, id, "cooldown", expected.cooldown.toString(), default = "0.0", shouldFix, problems)
      }
      syncLine(file, id, "skill_range", expected.range.toString(), default = "0", shouldFix, problems)
      syncLine(file, id, "element", "\"${expected.element}\"", default = "\"$DEFAULT_ELEMENT\"", shouldFix, problems)

      // The name is translated like the description, so its English text has to follow the resource's name.
      val nameKey = "SKILL_${id}_NAME"
      val currentName = namePattern.find(file.readText())?.groupValues?.get(1)?.removeSurrounding("\"")
      if (currentName != null && csv.get(nameKey) != currentName) {
        if (shouldFix) {
          csvDirty = csv.upsert(nameKey, currentName) || csvDirty
          logger.lifecycle("SkillDbSync: synced $nameKey English text from ${file.name} into skills.csv")
        } else {
          problems += "skills.csv: '$nameKey' en text is missing/stale vs the name in ${file.name} (id=$id)"
        }
      }

      for (language in csv.translations()) {
        for (key in listOf(nameKey, descriptionKey)) {
          if (csv.get(key, language).isNullOrBlank()) {
            problems += "skills.csv: '$key' has no '$language' translation (id=$id)"
          }
        }
      }

      for ((field, pattern, expectedValue) in listOf(
        Triple("tree", treePattern, expected.tree),
        Triple("sub_tree", subTreePattern, expected.subTree)
      )) {
        val currentText = file.readText()
        val current = pattern.find(currentText)?.groupValues?.get(1).orEmpty()

        if (current != expectedValue) {
          if (shouldFix) {
            val newText = if (pattern.containsMatchIn(currentText)) {
              pattern.replace(currentText) { "$field = \"$expectedValue\"" }
            } else {
              currentText.trimEnd('\n') + "\n$field = \"$expectedValue\"\n"
            }
            file.writeText(newText)
            logger.lifecycle("SkillDbSync: patched ${file.name}: $field '$current' -> '$expectedValue'")
          } else {
            problems += "${file.name}: $field='$current' but master_skill_tree.yml expects '$expectedValue' (id=$id)"
          }
        }
      }

      // The one thing the client needs to know beyond presentation: whether there is any way to cast this,
      // which decides whether the Skills window lets it be dragged to the hotbar.
      run {
        val currentText = file.readText()
        val currentIsPassive = isPassivePattern.find(currentText)?.groupValues?.get(1)?.toBoolean()
          ?: DEFAULT_IS_PASSIVE

        if (currentIsPassive != expected.isPassive) {
          if (shouldFix) {
            val newText = if (isPassivePattern.containsMatchIn(currentText)) {
              isPassivePattern.replace(currentText) { "is_passive = ${expected.isPassive}" }
            } else {
              currentText.trimEnd('\n') + "\nis_passive = ${expected.isPassive}\n"
            }
            file.writeText(newText)
            logger.lifecycle("SkillDbSync: patched ${file.name}: is_passive $currentIsPassive -> ${expected.isPassive}")
          } else {
            problems += "${file.name}: is_passive=$currentIsPassive but skills.yml expects ${expected.isPassive} (id=$id)"
          }
        }
      }

      // An empty list is the resource default, which a Godot save drops, so it is written as no line at all.
      for ((field, pattern, expectedValues) in listOf(
        Triple("prerequisite_ids", prerequisiteIdsPattern, expected.prerequisiteIds.map { it.toString() }),
        Triple("prerequisite_levels", prerequisiteLevelsPattern, expected.prerequisiteLevels.map { it.toString() })
      )) {
        val currentText = file.readText()
        val current = pattern.find(currentText)?.groupValues?.get(1).orEmpty()
          .split(',').map { it.trim() }.filter { it.isNotEmpty() }

        if (current != expectedValues) {
          if (shouldFix) {
            val line = if (expectedValues.isEmpty()) "" else packedIntLine(field, expectedValues)
            val newText = if (pattern.containsMatchIn(currentText)) {
              pattern.replace(currentText) { line }
            } else {
              currentText.trimEnd('\n') + "\n" + line
            }
            file.writeText(newText)
            logger.lifecycle("SkillDbSync: patched ${file.name}: $field $current -> $expectedValues")
          } else {
            problems += "${file.name}: $field=$current but master_skill_tree.yml expects $expectedValues (id=$id)"
          }
        }
      }

      // The English text itself is only server-sourced (and thus only checked/patched here) once
      // skills.yml actually declares a description for this skill - until then it's hand-authored
      // straight in skills.csv, same as every other still-unsynced client field.
      if (expected.description != null) {
        val currentEn = csv.get(descriptionKey)
        if (currentEn != expected.description) {
          if (shouldFix) {
            csvDirty = csv.upsert(descriptionKey, expected.description) || csvDirty
            logger.lifecycle("SkillDbSync: synced $descriptionKey English text from skills.yml into skills.csv")
          } else {
            problems += "skills.csv: '$descriptionKey' en text is missing/stale vs skills.yml description (id=$id)"
          }
        }
      }
    }

    val knownIds = expectedById.keys
    for ((id, file) in fileBySkillId) {
      if (id !in knownIds) {
        problems += "${file.name}: skill_id=$id has no corresponding entry in skills.yml (orphaned client resource)"
      }
    }

    // icon is hand-authored art with no server equivalent, so an unfinished one is a to-do rather than
    // drift - AttackResource.get_icon() already falls back to a visible placeholder.
    val missingIcons = fileBySkillId.filterKeys { it in knownIds }
      .filterValues { !iconPattern.containsMatchIn(it.readText()) }
      .keys.sorted()
    if (missingIcons.isNotEmpty()) {
      logger.warn(
        "SkillDbSync: ${missingIcons.size} of ${knownIds.size} skills have no icon yet " +
          "(ids: ${missingIcons.joinToString(", ")})"
      )
    }

    if (shouldFix && csvDirty) {
      skillsCsv.get().asFile.writeText(csv.render())
    }

    if (!shouldFix && problems.isNotEmpty()) {
      throw GradleException(
        "Skill DB drift between skills.yml/master_skill_tree.yml and the client Attack DB:\n" +
          problems.joinToString("\n") { "  - $it" } +
          "\nRun './gradlew syncSkillDb' to fix automatically."
      )
    }
  }

  private fun stubTres(id: Long, expected: Expected, descriptionKey: String): String {
    // Omitted when they equal the resource default, both to match what a Godot save leaves behind and
    // because the checks above read a missing line as that default.
    val maxLevelLine = if (expected.maxLevel != DEFAULT_MAX_LEVEL) "\nmax_level = ${expected.maxLevel}" else ""
    val targetTypeLine =
      if (expected.targetType != DEFAULT_TARGET_TYPE) "\ntarget_type = \"${expected.targetType}\"" else ""
    val aoeRadiusLine = if (expected.aoeRadius != null) "\naoe_radius = ${expected.aoeRadius}" else ""
    val castTimeLine = if (expected.castTime > 0.0) "\ncast_time = ${expected.castTime}" else ""
    val rangeLine = if (expected.range != 0) "\nskill_range = ${expected.range}" else ""
    val elementLine = if (expected.element != DEFAULT_ELEMENT) "\nelement = \"${expected.element}\"" else ""
    // Omitted for a skill outside the master tree: the resource default is the empty string the
    // check compares against, so a bestia skill wants no line rather than an empty one.
    val treeLine = if (expected.tree.isNotEmpty()) "\ntree = \"${expected.tree}\"" else ""
    val subTreeLine = if (expected.subTree.isNotEmpty()) "\nsub_tree = \"${expected.subTree}\"" else ""
    val isPassiveLine = if (expected.isPassive != DEFAULT_IS_PASSIVE) "\nis_passive = ${expected.isPassive}" else ""
    val prerequisiteLines = if (expected.prerequisiteIds.isEmpty()) "" else {
      "\n" + packedIntLine("prerequisite_ids", expected.prerequisiteIds.map { it.toString() }).trimEnd('\n') +
        "\n" + packedIntLine("prerequisite_levels", expected.prerequisiteLevels.map { it.toString() }).trimEnd('\n')
    }
    return """
    [gd_resource type="Resource" script_class="AttackResource" load_steps=2 format=3]

    [ext_resource type="Script" path="res://Game/Attack/attack_resource.gd" id="1_script"]

    [resource]
    script = ExtResource("1_script")
    skill_id = $id
    name = "${expected.name}"
    description_key = "$descriptionKey"
    mana_cost = ${expected.manaCost}
    cooldown = ${expected.cooldown}
    """.trimIndent() + maxLevelLine + targetTypeLine + aoeRadiusLine + castTimeLine + rangeLine + elementLine +
      treeLine + subTreeLine + isPassiveLine + prerequisiteLines + "\n"
  }

  /**
   * Checks the `field = value` line of [file] against [expected], and with [shouldFix] rewrites or appends it. A
   * missing line reads as [default], the resource default a Godot save drops; null means the line must be there.
   * Numbers compare by value, since Godot writes `60.0` where `skills.yml` says `60`.
   */
  private fun syncLine(
    file: File,
    id: Long,
    field: String,
    expected: String,
    default: String?,
    shouldFix: Boolean,
    problems: MutableList<String>,
  ) {
    val pattern = Regex("^$field\\s*=\\s*([^\\r\\n]*)", RegexOption.MULTILINE)
    val text = file.readText()
    val current = pattern.find(text)?.groupValues?.get(1)?.trim() ?: default
    val same = current == expected ||
      (current?.toDoubleOrNull() != null && current.toDoubleOrNull() == expected.toDoubleOrNull())
    if (same) return

    if (!shouldFix) {
      problems += "${file.name}: $field=$current but skills.yml expects $expected (id=$id)"
      return
    }
    val newText = if (pattern.containsMatchIn(text)) {
      pattern.replace(text) { "$field = $expected" }
    } else {
      text.trimEnd('\n', '\r') + "\n$field = $expected\n"
    }
    file.writeText(newText)
    logger.lifecycle("SkillDbSync: patched ${file.name}: $field $current -> $expected")
  }

  /** One `PackedInt32Array` property line the way a Godot save writes it, newline included. */
  private fun packedIntLine(field: String, values: List<String>): String =
    "$field = PackedInt32Array(${values.joinToString(", ")})\n"
}
