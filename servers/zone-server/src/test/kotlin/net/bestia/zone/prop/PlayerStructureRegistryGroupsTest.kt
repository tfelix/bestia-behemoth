package net.bestia.zone.prop

import io.mockk.mockk
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.prop.station.QueueEntry
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The tick looks only at these groups, so a stale one is a station that nobody ever works. */
class PlayerStructureRegistryGroupsTest {

  private val registry = PlayerStructureRegistry(mockk(relaxed = true), mockk(relaxed = true), mockk())

  @Test
  fun `a station waits for its owner while it has a queue and nobody else for it`() {
    val station = place(StaticEntityKind.WORKBENCH)
    place(StaticEntityKind.CHEST)
    assertEquals(emptyList(), idsWaitingForOwner())

    registry.setStationContents(station.id, listOf(QueueEntry(recipeId = 1, amount = 1)), emptyMap())
    assertEquals(listOf(station.id), idsWaitingForOwner())
    assertEquals(1, registry.waitingForOwner(OWNER).single().queue.size, "the group holds the entry of now")
    assertEquals(0, registry.waitingForOwner(OWNER + 1).size)

    registry.setWorker(station.id, WORKER)
    assertEquals(emptyList(), idsWaitingForOwner())

    registry.setWorker(station.id, null)
    assertEquals(listOf(station.id), idsWaitingForOwner())

    registry.setTakesAnyCrafter(station.id, true)
    assertEquals(emptyList(), idsWaitingForOwner())
  }

  @Test
  fun `a worker has one workplace, and none once it is let go`() {
    val station = place(StaticEntityKind.WORKBENCH)

    registry.setWorker(station.id, WORKER)
    assertEquals(station.id, registry.workplaceOf(WORKER)?.id)

    registry.setWorker(station.id, WORKER + 1)
    assertNull(registry.workplaceOf(WORKER))
  }

  @Test
  fun `a structure that is gone is in no group`() {
    val removed = place(StaticEntityKind.CHEST)
    val forgotten = place(StaticEntityKind.CHEST)
    assertEquals(2, registry.ofKind(StaticEntityKind.CHEST).size)

    registry.remove(removed.id, chunkX = 0, chunkY = 0)
    registry.forget(listOf(forgotten.id))

    assertEquals(0, registry.ofKind(StaticEntityKind.CHEST).size)
    assertEquals(0, registry.ofOwner(OWNER).size)
  }

  private fun idsWaitingForOwner(): List<Long> {
    return registry.waitingForOwner(OWNER).map { it.id }
  }

  private fun place(kind: StaticEntityKind): StructureEntry {
    return registry.place(kind, OWNER, ownerAccountId = 1L, Vec3L(0, 0, 0), yaw = 0f, chunkX = 0, chunkY = 0)
  }

  private companion object {
    const val OWNER = 42L
    const val WORKER = 7L
  }
}
