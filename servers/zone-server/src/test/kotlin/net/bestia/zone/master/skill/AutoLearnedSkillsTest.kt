package net.bestia.zone.master.skill

import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.skill.tree.MasterSkillPrerequisite
import net.bestia.zone.skill.tree.MasterSkillTreeNode
import net.bestia.zone.skill.tree.MasterSkillTreeRegistry
import kotlin.test.Test
import kotlin.test.assertEquals

class AutoLearnedSkillsTest {

  private val tree = MasterSkillTreeRegistry().apply {
    load(
      listOf(
        MasterSkillTreeNode(CARTOGRAPHY, "M_CARTOGRAPHY", maxLevel = 5, tree = "SURVIVAL"),
        MasterSkillTreeNode(
          COPY_CHART, "M_COPY_CHART", maxLevel = 1, tree = "SURVIVAL",
          prerequisites = listOf(MasterSkillPrerequisite(CARTOGRAPHY, 2)), autoLearned = true
        ),
      )
    )
  }
  private val grant = AutoLearnedSkills(tree)

  @Test
  fun `an auto-learned skill is known once its prerequisite is reached, and not before`() {
    val world = testWorld()
    val master = world.createEntity { }
    world.add(master, Master(masterId = 1L))
    val known = KnownSkills(mutableMapOf(CARTOGRAPHY to 1))
    world.add(master, known)

    assertEquals(0, grant.grantedLevel(world, master, COPY_CHART))

    known.learnOrUpdate(CARTOGRAPHY, 2)
    assertEquals(1, grant.grantedLevel(world, master, COPY_CHART))
  }

  @Test
  fun `a skill bought with points is not granted`() {
    val world = testWorld()
    val master = world.createEntity { }
    world.add(master, Master(masterId = 1L))
    world.add(master, KnownSkills(mutableMapOf(CARTOGRAPHY to 5)))

    assertEquals(0, grant.grantedLevel(world, master, CARTOGRAPHY))
  }

  @Test
  fun `the skill list shows an auto-learned skill at its level`() {
    val entries = MasterSkillListBuilder(tree).entriesFor(mapOf(CARTOGRAPHY to 2))

    assertEquals(1, entries.single { it.skillId == COPY_CHART }.level)
  }

  private companion object {
    const val CARTOGRAPHY = 33L
    const val COPY_CHART = 170L
  }
}
