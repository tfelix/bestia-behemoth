package net.bestia.zone.ai.ecs

import net.bestia.zone.ai.domain.bestia.OpenDevice
import net.bestia.zone.ai.profile.AiConfig
import net.bestia.zone.ai.profile.BestiaJob
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.item.ecs.CarryCapacity
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** A bestia under TEND orders seeing to its master's devices in its area, such as Mana Harvesters. */
class TenderTest {

  private lateinit var ai: AiPipelineFixture

  private val home = Vec3L(0, 0, 0)

  @BeforeEach
  fun setup() {
    ai = AiPipelineFixture()
  }

  private fun tender(job: BestiaJob = BestiaJob.TEND, fallback: BestiaJob? = null): EntityId {
    val id = ai.spawnMob("passive_wanderer", home, orders = AiConfig(job, fallbackJob = fallback))
    ai.world.add(id, OwnedBestia(masterId = MASTER, playerBestiaId = id))
    ai.world.add(id, Inventory(mutableListOf()))
    ai.world.add(id, CarryCapacity(0, 50))
    return id
  }

  private fun tended(id: EntityId): List<Long> = ai.tendedBy[id].orEmpty()

  @Test
  fun `a tender walks to a device that wants it and sees to it`() {
    val id = tender()
    ai.devicesNeedingCare += OpenDevice(1, Vec3L(8, 0, 0), fetch = emptyMap(), hasOutput = true)

    ai.tickUntil(describe = { "it never tended, standing at ${ai.positionOf(id)}" }) { 1L in tended(id) }

    assertTrue(ai.positionOf(id).distance(Vec3L(8, 0, 0)) <= 3, "it tended from afar")
  }

  @Test
  fun `it sees to the nearest device first, and to the next one after`() {
    val id = tender()
    ai.devicesNeedingCare += OpenDevice(1, Vec3L(9, 0, 0), fetch = emptyMap(), hasOutput = true)
    ai.devicesNeedingCare += OpenDevice(2, Vec3L(-5, 0, 0), fetch = emptyMap(), hasOutput = true)

    ai.tickUntil(describe = { "it tended only ${tended(id)}" }) { tended(id).size == 2 }

    assertEquals(listOf(2L, 1L), tended(id))
  }

  @Test
  fun `it fetches the dust a device wants from its chest on the way`() {
    val id = tender()
    val chest = ai.spawnChest(Vec3L(-6, 0, 0), structureId = 40, masterId = MASTER)
    ai.world.getOrThrow(chest, Inventory::class).addItem(Inventory.Item(ESSENCE, 20, weight = 1))
    ai.devicesNeedingCare += OpenDevice(1, Vec3L(6, 0, 0), fetch = mapOf(ESSENCE to 12), hasOutput = false)

    ai.tickUntil(describe = { "it never tended, standing at ${ai.positionOf(id)}" }) { 1L in tended(id) }

    assertEquals(8, ai.world.getOrThrow(chest, Inventory::class).getItems().sumOf { it.amount })
    assertEquals(12, ai.world.getOrThrow(id, Inventory::class).getItems().filter { it.itemId == ESSENCE }.sumOf { it.amount })
  }

  @Test
  fun `a device outside its area is left alone`() {
    val id = tender()
    ai.devicesNeedingCare += OpenDevice(1, Vec3L(400, 0, 0), fetch = emptyMap(), hasOutput = true)

    ai.tick(times = 20 * 10)

    assertTrue(tended(id).isEmpty(), "it tended a device out of its area")
  }

  @Test
  fun `a gatherer tends once nothing is left to gather`() {
    val id = tender(job = BestiaJob.GATHER, fallback = BestiaJob.TEND)
    ai.devicesNeedingCare += OpenDevice(1, Vec3L(5, 0, 0), fetch = emptyMap(), hasOutput = true)

    ai.tickUntil(describe = { "the fallback never tended" }) { 1L in tended(id) }
  }

  private companion object {
    const val MASTER = 7L
    const val ESSENCE = 247L
  }
}
