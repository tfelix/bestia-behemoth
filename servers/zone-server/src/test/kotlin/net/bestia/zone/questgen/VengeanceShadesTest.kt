package net.bestia.zone.questgen

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.core.WorldConfig
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.bestia.persistence.Bestia
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.identity.ecs.BestiaTag
import net.bestia.zone.questgen.ecs.VengeanceShades
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import net.bestia.zone.spawn.BestiaEntitySpawner
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.stream.ChunkService
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.world.time.BestiaDateTime
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/** One oath against Varn is being kept; Bram fell on a field at 100/200 m. */
class VengeanceShadesTest {

  private val world = testWorld()
  private val view = mockk<WorldView> { every { read<Any?>(any()) } answers { firstArg<World.() -> Any?>().invoke(world) } }

  private val running = mutableListOf(StoredQuestPlan(vengeancePlan(avenger = 4, slain = BRAM, slayer = 6)).apply { state = StoredQuestPlan.State.RUNNING })
  private val plans = mockk<StoredQuestPlanRepository> { every { findAllByState(StoredQuestPlan.State.RUNNING) } answers { running } }

  private var now = NIGHT
  private val clock = mockk<BestiaClock> { every { now() } answers { now } }

  private val shade = Bestia(id = SHADE_SPECIES, identifier = "vengeful_shade", levelMin = 1, levelMax = 99, experienceReward = 1, health = 10, mana = 1)
  private val catalogue = mockk<BestiaCatalogue> { every { byIdentifier("vengeful_shade") } returns shade }
  private val spawner = mockk<BestiaEntitySpawner> {
    every { spawnMob(any(), any<Long>(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } answers {
      world.createEntity { id -> add(id, EntityVisual(VisualKind.BESTIA, secondArg())) }
    }
  }
  private val worldService = mockk<WorldService> { every { config } returns WorldConfig(seed = 1, voxelSize = 1.0) }
  private val chunks = mockk<ChunkService> { every { surfaceElevationAt(any(), any()) } returns 12.0 }

  private val shades = VengeanceShades(plans, clock, view, spawner, catalogue, worldService, chunks)

  @Test
  fun `the shade rises on the field at night, named after its slayer, at the quest's level, and only once`() {
    shades.walk()
    shades.walk()

    val risen = shadesStanding()
    assertEquals(1, risen.size)
    assertEquals(BestiaTag("Varn", ""), world.get(risen.single(), BestiaTag::class))
    verify(exactly = 1) { spawner.spawnMob(world, SHADE_SPECIES, match { it.x == 100L && it.y == 200L }, persistent = false, homePosition = any(), level = 30) }
  }

  @Test
  fun `a node raises no shade on a field of another node`() {
    val elsewhere = VengeanceShades(plans, clock, view, spawner, catalogue, worldService, chunks, ownGround = { false })

    elsewhere.walk()

    assertEquals(0, shadesStanding().size)
  }

  @Test
  fun `it is gone by day, and when the oath is settled`() {
    shades.walk()
    now = DAY
    shades.walk()
    assertEquals(0, shadesStanding().size)

    now = NIGHT
    shades.walk()
    running.clear()
    shades.walk()
    assertEquals(0, shadesStanding().size)
  }

  @Test
  fun `a shade struck down rests until the next night`() {
    shades.walk()
    world.destroy(shadesStanding().single())

    shades.walk()
    assertEquals(0, shadesStanding().size)

    now = DAY
    shades.walk()
    now = NIGHT
    shades.walk()
    assertEquals(1, shadesStanding().size)
  }

  private fun shadesStanding(): List<EntityId> {
    val standing = mutableListOf<EntityId>()
    world.query(BestiaTag::class).each { standing += it }

    return standing
  }

  private companion object {
    const val BRAM = 5
    val NIGHT = BestiaDateTime(1, 1, 1, 23, 0, 0)
    val DAY = BestiaDateTime(1, 1, 2, 12, 0, 0)
  }
}
