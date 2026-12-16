import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import com.fasterxml.jackson.dataformat.yaml.YAMLGenerator
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import java.awt.Image
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO

/**
 * Writes what the docs' Attack Database takes from the game: every skill icon of the client's Attack DB, named by
 * the skill's identifier, and the Master skill tree as data.
 */
abstract class AttackDocsTask : DefaultTask() {

  private companion object {
    const val ICON_SIZE = 128
    const val DEFAULT_ELEMENT = "NORMAL"

    val SKILL_ID = Regex("""^skill_id = (\d+)""", RegexOption.MULTILINE)
    val PROPERTY = Regex("""^(\w+) = "?([^"\r\n]*)"?""", RegexOption.MULTILINE)
    val TEXTURE = Regex("""\[ext_resource type="Texture2D"[^\]]*path="res://([^"]+)"[^\]]*id="([^"]+)"""")
    val ICON = Regex("""^icon = ExtResource\("([^"]+)"\)""", RegexOption.MULTILINE)

    val TABLE = Regex("""\[table=(\d+)](.*?)\[/table]""", RegexOption.DOT_MATCHES_ALL)
    val CELL = Regex("""\[cell](.*?)\[/cell]""", RegexOption.DOT_MATCHES_ALL)
    val FLAVOR = Regex("""^\s*\[i](.*?)\[/i][ \t]*(\n|$)""", RegexOption.DOT_MATCHES_ALL)
    val TAG = Regex("""\[/?(b|i)]""")
    val PARAGRAPH_BREAK = Regex("""\n\s*\n""")

    const val HEADER = "# Generated from bestia-behemoth by `./gradlew :zone-server:exportAttackDocs`. " +
        "Do not edit: change the skill there.\n\n"
  }

  @get:InputFile
  abstract val skillsYml: RegularFileProperty

  @get:InputFile
  abstract val masterSkillTreeYml: RegularFileProperty

  @get:InputDirectory
  abstract val clientDbDir: DirectoryProperty

  @get:InputDirectory
  abstract val clientDir: DirectoryProperty

  @get:InputFile
  abstract val skillsCsv: RegularFileProperty

  @get:OutputFile
  abstract val masterSkillsData: RegularFileProperty

  @get:OutputDirectory
  abstract val iconDir: DirectoryProperty

  private data class SkillDto(val id: Long, val identifier: String, val description: String? = null)
  private data class SkillsFile(val skills: List<SkillDto> = emptyList())
  private data class PrerequisiteDto(val skill: String, val level: Int)
  private data class TreeNodeDto(
    val skill: String,
    val maxLevel: Int,
    val tree: String,
    val subTree: String? = null,
    val prerequisites: List<PrerequisiteDto> = emptyList()
  )
  private data class TreeFile(val skills: List<TreeNodeDto> = emptyList())

  /** A client `AttackResource`: the numbers the Skills window shows, and the icon's path below the client project. */
  private data class Resource(val properties: Map<String, String>, val icon: String?)

  @JsonInclude(JsonInclude.Include.NON_NULL)
  private data class MasterSkill(
    val skill: String,
    val name: String,
    val tree: String,
    val subTree: String?,
    val maxLevel: Int,
    val passive: Boolean,
    val icon: String?,
    val element: String?,
    val mana: Int?,
    val castTime: Double?,
    val cooldown: Double?,
    val range: Int?,
    val area: Double?,
    val requires: String?,
    val flavor: String?,
    val description: String?
  )

  @TaskAction
  fun run() {
    val mapper = ObjectMapper(YAMLFactory()).registerKotlinModule()
      .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)

    val skills = mapper.readValue(skillsYml.get().asFile, SkillsFile::class.java).skills
    val tree = mapper.readValue(masterSkillTreeYml.get().asFile, TreeFile::class.java).skills
    val resources = readResources()

    exportIcons(skills, resources)
    exportMasterSkills(skills, tree, resources)
  }

  private fun readResources(): Map<Long, Resource> {
    val files = clientDbDir.get().asFile.listFiles { file -> file.extension == "tres" }.orEmpty()

    return files.mapNotNull { file ->
      val text = file.readText()
      val id = SKILL_ID.find(text)?.groupValues?.get(1)?.toLong() ?: return@mapNotNull null
      val textures = TEXTURE.findAll(text).associate { it.groupValues[2] to it.groupValues[1] }
      val icon = ICON.find(text)?.let { textures[it.groupValues[1]] }
      val properties = PROPERTY.findAll(text).associate { it.groupValues[1] to it.groupValues[2] }

      id to Resource(properties, icon)
    }.toMap()
  }

  private fun iconName(skill: SkillDto): String {
    return "${skill.identifier.lowercase()}.png"
  }

  private fun exportIcons(skills: List<SkillDto>, resources: Map<Long, Resource>) {
    val target = iconDir.get().asFile.apply { mkdirs() }
    val written = mutableSetOf<String>()

    for (skill in skills) {
      val path = resources[skill.id]?.icon ?: continue
      val source = clientDir.get().asFile.resolve(path)
      val file = target.resolve(iconName(skill))
      val bytes = scaledDown(source)

      if (!file.exists() || !file.readBytes().contentEquals(bytes)) {
        file.writeBytes(bytes)
      }
      written += file.name
    }

    target.listFiles { file -> file.extension == "png" && file.name !in written }.orEmpty().forEach { it.delete() }
    logger.lifecycle("AttackDocs: ${written.size} icons in $target")
  }

  private fun scaledDown(source: File): ByteArray {
    val image = ImageIO.read(source) ?: throw GradleException("$source is not an image")
    val longest = maxOf(image.width, image.height)
    if (longest <= ICON_SIZE) {
      return source.readBytes()
    }

    val width = image.width * ICON_SIZE / longest
    val height = image.height * ICON_SIZE / longest
    val scaled = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
    val graphics = scaled.createGraphics()
    graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
    graphics.drawImage(image.getScaledInstance(width, height, Image.SCALE_AREA_AVERAGING), 0, 0, null)
    graphics.dispose()

    val out = ByteArrayOutputStream()
    ImageIO.write(scaled, "png", out)
    return out.toByteArray()
  }

  private fun exportMasterSkills(skills: List<SkillDto>, tree: List<TreeNodeDto>, resources: Map<Long, Resource>) {
    val skillByIdentifier = skills.associateBy { it.identifier }
    val csv = LocalizationCsv.load(skillsCsv.get().asFile)

    fun skillOf(identifier: String): SkillDto {
      return skillByIdentifier[identifier]
        ?: throw GradleException("master_skill_tree.yml names $identifier, which skills.yml does not define")
    }

    fun nameOf(identifier: String): String {
      val id = skillOf(identifier).id
      return csv.get("SKILL_${id}_NAME")
        ?: throw GradleException("skills.csv has no SKILL_${id}_NAME, run ./gradlew syncSkillDb")
    }

    val entries = tree.map { node ->
      val skill = skillOf(node.skill)
      val resource = resources[skill.id]
        ?: throw GradleException("${node.skill} has no client resource, run ./gradlew syncSkillDb")

      val text = skill.description?.replace("\r\n", "\n")?.trim().orEmpty()
      val flavor = FLAVOR.find(text)
      val technical = text.substring(flavor?.range?.last?.plus(1) ?: 0).trim()
      // A value that changes per level is a column of the description's table, and one number would contradict it.
      val columns = CELL.findAll(technical).map { it.groupValues[1].replace(TAG, "") }.toSet()

      val passive = resource.properties["is_passive"] == "true"
      fun stat(property: String, column: String): String? {
        return resource.properties[property]?.takeUnless { passive || column in columns || it.toDouble() <= 0.0 }
      }

      MasterSkill(
        skill = skill.identifier.lowercase(),
        name = nameOf(node.skill),
        tree = label(node.tree),
        subTree = node.subTree?.let { label(it) },
        maxLevel = node.maxLevel,
        passive = passive,
        icon = resource.icon?.let { iconName(skill) },
        element = if (passive) null else resource.properties["element"] ?: DEFAULT_ELEMENT,
        mana = stat("mana_cost", "Mana")?.toInt(),
        castTime = stat("cast_time", "Cast time")?.toDouble(),
        cooldown = stat("cooldown", "Cooldown")?.toDouble(),
        range = stat("skill_range", "Range")?.toInt(),
        area = stat("aoe_radius", "Radius")?.toDouble(),
        requires = node.prerequisites
          .joinToString(", ") { "${nameOf(it.skill)} Lv. ${it.level}" }
          .ifEmpty { null },
        flavor = flavor?.groupValues?.get(1)?.replace(TAG, "")?.trim(),
        description = toHtml(technical).ifEmpty { null }
      )
    }

    val writer = ObjectMapper(
      YAMLFactory()
        .disable(YAMLGenerator.Feature.WRITE_DOC_START_MARKER)
        .enable(YAMLGenerator.Feature.LITERAL_BLOCK_STYLE)
        .disable(YAMLGenerator.Feature.SPLIT_LINES)
    )
    masterSkillsData.get().asFile.writeText(HEADER + writer.writeValueAsString(entries))
    logger.lifecycle("AttackDocs: ${entries.size} Master skills in ${masterSkillsData.get().asFile}")
  }

  private fun label(treeName: String): String {
    return treeName.lowercase().replaceFirstChar { it.uppercase() }
  }

  /** The BBCode the skill descriptions use - bold, italics and tables - as HTML. */
  private fun toHtml(bbCode: String): String {
    val blocks = mutableListOf<String>()
    var position = 0

    for (table in TABLE.findAll(bbCode)) {
      blocks += paragraphs(bbCode.substring(position, table.range.first))
      blocks += tableOf(table.groupValues[1].toInt(), table.groupValues[2])
      position = table.range.last + 1
    }
    blocks += paragraphs(bbCode.substring(position))

    return blocks.joinToString("\n")
  }

  private fun paragraphs(text: String): List<String> {
    return text.split(PARAGRAPH_BREAK)
      .map { it.trim() }
      .filter { it.isNotEmpty() }
      .map { "<p>${inline(it).replace("\n", "<br>")}</p>" }
  }

  private fun tableOf(columnCount: Int, body: String): String {
    val rows = CELL.findAll(body).map { inline(it.groupValues[1].trim()) }.chunked(columnCount).toList()
    val head = rows.first().joinToString("") { "<th>${it.removeSurrounding("<strong>", "</strong>")}</th>" }
    val lines = rows.drop(1).joinToString("") { row -> "<tr>${row.joinToString("") { "<td>$it</td>" }}</tr>" }

    return "<table class=\"table table-sm\"><thead><tr>$head</tr></thead><tbody>$lines</tbody></table>"
  }

  private fun inline(text: String): String {
    return text
      .replace("&", "&amp;")
      .replace("<", "&lt;")
      .replace(">", "&gt;")
      .replace("[b]", "<strong>")
      .replace("[/b]", "</strong>")
      .replace("[i]", "<em>")
      .replace("[/i]", "</em>")
  }
}
