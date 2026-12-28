package net.bestia.zone.master.persistence

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.bestia.zone.account.BodyType
import net.bestia.zone.account.Face
import net.bestia.zone.account.Hairstyle
import net.bestia.zone.account.SavePointService
import net.bestia.zone.account.persistence.Master
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.skill.tree.MasterSkillTreeNode
import net.bestia.zone.skill.tree.MasterSkillTreeRegistry
import net.bestia.zone.identity.ecs.Master as MasterComponent
import net.bestia.zone.casting.ecs.SkillCooldowns
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.battle.ecs.exp.Exp
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.ecs.status.Mana
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.account.persistence.LearnedSkill
import net.bestia.zone.account.persistence.LearnedSkillRepository
import net.bestia.zone.skill.persistence.Skill
import net.bestia.zone.skill.persistence.SkillRepository
import net.bestia.zone.workexp.WorkExpLedger
import net.bestia.zone.world.SpawnPointAvailability
import net.bestia.worldgen.core.Faction
import net.bestia.zone.identity.ecs.FactionMembership
import org.junit.jupiter.api.Test
import java.time.Instant
import java.awt.Color
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * What a master takes with it out of the world - in particular that leaving while dead resolves the
 * respawn on the way out, rather than storing the spot it was killed on.
 */
class MasterEntityPersisterTest {

  private val masterId = 5L
  private val savePoint = Vec3L(10, 20, 30)

  private val row = Master(
    account = mockk(relaxed = true),
    slot = 0,
    name = "Tester",
    hairColor = Color.BLACK,
    skinColor = Color.WHITE,
    hair = Hairstyle.entries.first(),
    face = Face.entries.first(),
    body = BodyType.entries.first(),
  ).also { it.spawnPosition = savePoint }

  private val repository = mockk<MasterRepository> {
    every { findByIdForUpdate(any()) } returns row
    every { save(any()) } returns row
  }

  private val learnedSkills = mockk<LearnedSkillRepository>(relaxed = true) {
    every { findAllByMasterId(any()) } returns emptyList()
  }
  private val skills = mockk<SkillRepository> {
    every { getReferenceById(any()) } answers { mockk<Skill> { every { id } returns firstArg() } }
  }
  private val skillTree = MasterSkillTreeRegistry().apply {
    load(listOf(TREE_SKILL_ID, OTHER_TREE_SKILL_ID).map { MasterSkillTreeNode(it, "SKILL_$it", 5, "NOVICE") })
  }

  private val startTowns = mockk<SpawnPointAvailability> {
    every { offered() } returns listOf(
      startTown("Far Town", Vec3L(5000, 5000, 10)),
      startTown("Near Town", Vec3L(100, 100, 10)),
    )
    every { isHomeTile(any()) } returns false
  }
  private val savePoints = SavePointService(mockk(), mockk(), startTowns, worldService = mockk())

  private val sut = MasterEntityPersister(repository, learnedSkills, skills, skillTree, savePoints)

  private fun startTown(name: String, position: Vec3L): SpawnPointAvailability.Offer {
    return SpawnPointAvailability.Offer(1, name, "town", position, settlementIndex = 0, population = 100)
  }

  private fun World.master(dead: Boolean) = createEntity { eid ->
    add(eid, MasterComponent(masterId, "Tester"))
    add(eid, Position(70, 71, 72))
    add(eid, Health(current = if (dead) 0 else 123, max = 200))
    add(eid, Mana(current = 45, max = 90))
    if (dead) add(eid, Dead())
  }

  @Test
  fun `a living master keeps where it stood and the health and mana it had`() {
    val world = testWorld()
    val id = world.master(dead = false)

    sut.persist(listOfNotNull(sut.snapshot(world, id)))

    assertEquals(Vec3L(70, 71, 72), row.currentPosition)
    assertEquals(123, row.currentHealth)
    assertEquals(45, row.currentMana)
  }

  @Test
  fun `a master that left dead is stored at its save point with one hit point`() {
    val world = testWorld()
    val id = world.master(dead = true)

    sut.persist(listOfNotNull(sut.snapshot(world, id)))

    assertEquals(savePoint, row.currentPosition)
    assertEquals(1, row.currentHealth)
  }

  @Test
  fun `a master that left dead without a save point gets the start town nearest to where it fell`() {
    row.spawnPosition = Vec3L.ZERO
    val world = testWorld()
    val id = world.master(dead = true)

    sut.persist(listOfNotNull(sut.snapshot(world, id)))

    assertEquals(Vec3L(100, 100, 10), row.spawnPosition)
    assertEquals("Near Town", row.homeSettlementName)
    assertEquals(Vec3L(100, 100, 10), row.currentPosition)
  }

  @Test
  fun `the exp towards the next level is stored with the master`() {
    val world = testWorld()
    val id = world.master(dead = false)
    world.add(id, Exp(345))

    sut.persist(listOfNotNull(sut.snapshot(world, id)))

    assertEquals(345, row.exp)
  }

  @Test
  fun `the Order, the time unsworn and the rank points are stored with the master`() {
    val world = testWorld()
    val id = world.master(dead = false)
    val swornAt = Instant.parse("2026-11-01T10:00:00Z")
    world.add(id, FactionMembership(Faction.ETERNITY, swornAt, unswornUntil = null, rankPoints = 40))

    sut.persist(listOfNotNull(sut.snapshot(world, id)))

    assertEquals(Faction.ETERNITY, row.faction)
    assertEquals(swornAt, row.factionSwornAt)
    assertNull(row.unswornUntil)
    assertEquals(40, row.factionRankPoints)
  }

  @Test
  fun `the point up to which work was paid is stored with the master`() {
    val world = testWorld()
    val id = world.master(dead = false)
    world.add(id, WorkExpLedger(paidUntilMs = 1_800_000_123_000L))

    sut.persist(listOfNotNull(sut.snapshot(world, id)))

    assertEquals(1_800_000_123_000L, row.workExpPaidUntil)
  }

  @Test
  fun `a skill still cooling down is stored with the master, a ready one is not`() {
    val world = testWorld()
    val id = world.master(dead = false)
    val inAnHour = System.currentTimeMillis() + 3_600_000L
    world.add(id, SkillCooldowns(mutableMapOf(1L to inAnHour, 2L to 1L)))

    sut.persist(listOfNotNull(sut.snapshot(world, id)))

    val restored = SkillCooldowns.decode(row.skillCooldowns)
    assertEquals(mapOf(1L to inAnHour), restored.pendingAt(0L))
  }

  @Test
  fun `a master's writes are keyed by the master, not by the shared entity rows`() {
    val world = testWorld()
    val id = world.master(dead = false)

    assertEquals(masterId, sut.snapshot(world, id)?.writeKey)
  }

  @Test
  fun `learned levels are saved with the points that bought them`() {
    val world = testWorld()
    val id = world.master(dead = false)
    world.add(id, KnownSkills(mutableMapOf(TREE_SKILL_ID to 2, OTHER_TREE_SKILL_ID to 1)))
    val known = mockk<LearnedSkill>(relaxed = true) {
      every { skill } returns mockk skill@{ every { this@skill.id } returns OTHER_TREE_SKILL_ID }
      every { level } returns 1
    }
    every { learnedSkills.findAllByMasterId(any()) } returns listOf(known)
    val inserted = slot<LearnedSkill>()
    every { learnedSkills.save(capture(inserted)) } answers { firstArg() }

    sut.persist(listOfNotNull(sut.snapshot(world, id)))

    // The new skill is inserted; the one already stored at its level is left alone.
    verify(exactly = 1) { learnedSkills.save(any()) }
    assertEquals(TREE_SKILL_ID, inserted.captured.skill.id)
    assertEquals(2, inserted.captured.level)
  }

  @Test
  fun `a skill the tree no longer has is not written`() {
    val world = testWorld()
    val id = world.master(dead = false)
    world.add(id, KnownSkills(mutableMapOf(GONE_SKILL_ID to 3)))

    sut.persist(listOfNotNull(sut.snapshot(world, id)))

    verify(exactly = 0) { learnedSkills.save(any()) }
  }

  private companion object {
    const val TREE_SKILL_ID = 1L
    const val OTHER_TREE_SKILL_ID = 2L
    const val GONE_SKILL_ID = 99L
  }
}
