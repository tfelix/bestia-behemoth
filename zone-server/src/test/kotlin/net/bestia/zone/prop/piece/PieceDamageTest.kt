package net.bestia.zone.prop.piece

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.core.WorldConfig
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.prop.PlayerStructureDestroyedEvent
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.PropKindRegistry
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.prop.StructureSalvage
import net.bestia.zone.structure.StructureCollision
import net.bestia.zone.world.WorldService
import org.junit.jupiter.api.Test
import org.springframework.context.ApplicationEventPublisher

class PieceDamageTest {

  private val entries = HashMap<Long, StructureEntry>()

  private val structures: PlayerStructureRegistry = mockk(relaxed = true) {
    every { of(any()) } answers { entries[firstArg()] }
    every { setWear(any(), any(), any()) } answers {
      val id = firstArg<Long>()
      entries[id] = entries.getValue(id).copy(missingHp = secondArg())
    }
  }

  private val collision = mockk<StructureCollision>(relaxed = true)
  private val stream = mockk<PieceStream>(relaxed = true)
  private val salvage = mockk<StructureSalvage>(relaxed = true)
  private val events = mockk<ApplicationEventPublisher>(relaxed = true)

  private val worldService: WorldService = mockk {
    every { config } returns WorldConfig(seed = 1L, chunkSize = 32, voxelSize = 1.0)
  }

  private val damage = PieceDamage(
    structures, PropKindRegistry().also { it.load() }, collision, stream, salvage, events, worldService
  )

  @Test
  fun `hits on one piece in a tick are written once, as their sum`() {
    entries[PIECE] = wall()

    damage.queue(PIECE, 40, ATTACKER, OTHER_ACCOUNT)
    damage.queue(PIECE, 60, ATTACKER, OTHER_ACCOUNT)
    damage.apply(testWorld())

    verify(exactly = 1) { structures.setWear(PIECE, 100, 0) }
    verify { stream.damaged(match { it.id == PIECE && it.missingHp == 100 }, 100) }
    verify(exactly = 0) { collision.fall(any()) }
  }

  @Test
  fun `a piece that loses all its health comes down and leaves its walls`() {
    entries[PIECE] = wall(missingHp = 250)

    damage.queue(PIECE, 100, ATTACKER, OTHER_ACCOUNT)
    damage.apply(testWorld())

    verify { structures.remove(PIECE, 0, 0) }
    verify { collision.fall(PIECE) }
    verify { events.publishEvent(match<PlayerStructureDestroyedEvent> { it.structureId == PIECE }) }
  }

  @Test
  fun `a piece somebody has promoted is left to the entity path`() {
    entries[PIECE] = wall()
    val world = testWorld()
    world.createEntity(PIECE) { }

    damage.queue(PIECE, 400, ATTACKER, OTHER_ACCOUNT)
    damage.apply(world)

    verify(exactly = 0) { structures.setWear(any(), any(), any()) }
    verify(exactly = 0) { collision.fall(any()) }
  }

  private fun wall(missingHp: Int = 0): StructureEntry {
    return StructureEntry(
      id = PIECE,
      kind = StaticEntityKind.STRUCTURE_WALL,
      ownerMasterId = 1L,
      ownerAccountId = OWNER_ACCOUNT,
      position = Vec3L(4, 5, 10),
      yaw = 0f,
      missingHp = missingHp
    )
  }

  private companion object {
    const val PIECE = 9001L
    const val ATTACKER = 77L
    const val OWNER_ACCOUNT = 1L
    const val OTHER_ACCOUNT = 2L
  }
}
