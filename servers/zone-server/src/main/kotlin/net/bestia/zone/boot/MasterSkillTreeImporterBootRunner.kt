package net.bestia.zone.boot

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.skill.tree.MasterSkillPrerequisite
import net.bestia.zone.skill.tree.MasterSkillTreeNode
import net.bestia.zone.skill.tree.MasterSkillTreeRegistry
import net.bestia.zone.skill.persistence.SkillRepository
import org.springframework.boot.CommandLineRunner
import org.springframework.core.annotation.Order
import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Component

/**
 * Loads the master skill tree (nodes + prerequisite DAG) from `master_skill_tree.yml` into
 * [MasterSkillTreeRegistry]. This is config, not player state, so it lives entirely in memory and
 * is never persisted to the database. Ordered after [SkillImporterBootRunner] (102) since it
 * resolves skill references by identifier against already-imported `Skill` rows.
 */
@Component
@Order(103)
class MasterSkillTreeImporterBootRunner(
  private val skillRepository: SkillRepository,
  private val masterSkillTreeRegistry: MasterSkillTreeRegistry
) : CommandLineRunner {

  data class MasterSkillTreeYmlDto(
    val skills: List<NodeDto>
  ) {
    data class NodeDto(
      val skill: String,
      val maxLevel: Int,
      val prerequisites: List<PrerequisiteDto> = emptyList(),

      /**
       * Which tree and sub-tree the node sits in. Required (no default): every node in the file
       * declares one today, and a node silently missing its tree would silently escape both the
       * Basic-Skill tree gate and the 5-point sub-tree gate in [MasterSkillTreeService] rather
       * than failing the boot. [subTree] stays optional - a tree's trunk skills have none.
       */
      val tree: String,
      val subTree: String? = null,
      val autoLearned: Boolean = false,
    )

    data class PrerequisiteDto(
      val skill: String,
      val level: Int
    )
  }

  override fun run(vararg args: String?) {
    val objectMapper = ObjectMapper(YAMLFactory()).apply {
      registerKotlinModule()
    }

    val resource = ClassPathResource("master_skill_tree.yml")
    val dto = resource.inputStream.use { objectMapper.readValue(it, MasterSkillTreeYmlDto::class.java) }

    val skillIds = skillRepository.findAll().associate { it.identifier to it.id }
    val nodes = dto.skills.map { toNode(it, skillIds) }
    masterSkillTreeRegistry.load(nodes)

    LOG.info { "Master skill tree loaded: ${nodes.size} nodes" }
  }

  private fun toNode(dto: MasterSkillTreeYmlDto.NodeDto, skillIds: Map<String, Long>): MasterSkillTreeNode {
    val skillId = skillIds[dto.skill]
      ?: error("Master skill tree references unknown skill '${dto.skill}'")

    val prerequisites = dto.prerequisites.map { prerequisite ->
      val prerequisiteSkillId = skillIds[prerequisite.skill]
        ?: error("Master skill tree node '${dto.skill}' references unknown prerequisite skill '${prerequisite.skill}'")

      MasterSkillPrerequisite(
        prerequisiteSkillId = prerequisiteSkillId,
        requiredLevel = prerequisite.level
      )
    }

    return MasterSkillTreeNode(
      skillId = skillId,
      identifier = dto.skill,
      maxLevel = dto.maxLevel,
      tree = dto.tree,
      subTree = dto.subTree,
      prerequisites = prerequisites,
      autoLearned = dto.autoLearned,
    )
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
