package net.bestia.zone.item.ecs

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.battle.Element
import net.bestia.zone.battle.ecs.effects.ActiveStatusEffect
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.status.HarmShield
import net.bestia.zone.config.WorldRulesConfig
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.EcsWorld
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.container.LooseInstanceDisposal
import net.bestia.zone.item.loot.LootItemEntitySpawner
import net.bestia.zone.item.material.ItemMaterial
import net.bestia.zone.item.material.ItemMaterialRegistry
import net.bestia.zone.item.persistence.Item
import net.bestia.zone.item.persistence.ItemRepository
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.persistence.PersistedEntityDeletionQueue
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import net.bestia.zone.item.stat.ItemStatCatalog
import org.junit.jupiter.api.Test
import net.bestia.zone.world.mana.ManaEmission
import net.bestia.zone.world.mana.ManaEmissionConfig
import net.bestia.zone.world.mana.ManaField

class GroundItemDamageTest {

  private val blueprint = Item(id = 16L, identifier = "blueprint", weight = 1, type = Item.ItemType.ETC, material = ItemMaterial.PAPER)
  private val sword = Item(id = 19L, identifier = "sword", weight = 120, type = Item.ItemType.ETC, material = ItemMaterial.METAL)

  private val crystal =
    Item(id = 6L, identifier = "mana_crystal", weight = 30, type = Item.ItemType.ETC, material = ItemMaterial.CRYSTAL)

  private val itemRepository =
    mockk<ItemRepository> { every { findAll() } returns listOf(blueprint, sword, crystal) }
  private val manaField = ManaField()
  private val deletionQueue = PersistedEntityDeletionQueue()
  private val instanceDisposal = mockk<LooseInstanceDisposal>(relaxed = true)

  private val sut = GroundItemDamage(
    itemTemplates = ItemTemplateRegistry(itemRepository),
    materials = ItemMaterialRegistry().also { it.load() },
    groundStackRemoval = GroundStackRemoval(deletionQueue),
    asyncJobExecutor = AsyncJobExecutor(workerCount = 1),
    looseInstanceDisposal = instanceDisposal,
    manaRelease = GroundStackManaRelease(
      ItemTemplateRegistry(itemRepository), ManaEmission(manaField, ManaEmissionConfig())
    ),
  )

  private val spawner = LootItemEntitySpawner(WorldRulesConfig(tickRate = 20), mockk(relaxed = true), ItemStatCatalog())

  private fun EcsWorld.stackOf(item: Item): EntityId {
    return spawner.spawnLootItem(this, itemId = item.id, amount = 5, pos = Vec3L(0, 0, 0))
  }

  @Test
  fun `fire burns paper in one hit`() {
    val world = testWorld()
    val stack = world.stackOf(blueprint)

    sut.damage(world, stack, 10, Element.FIRE)

    assertFalse(world.isAlive(stack))
    assertEquals(listOf(stack), deletionQueue.drainAll())
  }

  @Test
  fun `a shattered stack of mana crystals lets its mana go where it lay`() {
    val world = testWorld()
    val stack = world.stackOf(crystal)

    sut.damage(world, stack, 100_000, Element.NORMAL)

    assertFalse(world.isAlive(stack))
    assertEquals(5 * 10 * ManaField.DELTA_PER_MOTE, manaField.deltaAt(0.0, 0.0), 1e-9)
  }

  /** It lay in no container, so nothing else would ever delete its row. */
  @Test
  fun `a burnt unique item takes its instance with it`() {
    val world = testWorld()
    val chart = spawner.spawnLootItem(world, itemId = blueprint.id, amount = 1, pos = Vec3L(0, 0, 0), uniqueId = 77L)

    sut.damage(world, chart, 10, Element.FIRE)

    verify(timeout = 1000) { instanceDisposal.destroy(77L) }
  }

  @Test
  fun `a plain item has no instance to delete`() {
    val world = testWorld()
    val stack = world.stackOf(blueprint)

    sut.damage(world, stack, 10, Element.FIRE)

    verify(exactly = 0, timeout = 200) { instanceDisposal.destroy(any()) }
  }

  @Test
  fun `fire does nothing to metal`() {
    val world = testWorld()
    val stack = world.stackOf(sword)

    sut.damage(world, stack, 1000, Element.FIRE)

    assertEquals(0, world.get(stack, GroundItemIntegrity::class)!!.lost)
  }

  @Test
  fun `a hit at the hardness does nothing however often it lands`() {
    val world = testWorld()
    val stack = world.stackOf(sword)

    repeat(100) { sut.damage(world, stack, 15, Element.NORMAL) }

    assertEquals(0, world.get(stack, GroundItemIntegrity::class)!!.lost)
  }

  @Test
  fun `a destroyed stack vanishes as a death`() {
    val world = testWorld()
    val stack = world.stackOf(blueprint)
    var deadWhenDestroyed = false
    world.onDeparture { id, _ -> if (id == stack) deadWhenDestroyed = world.has(id, Dead::class) }

    sut.damage(world, stack, 10, Element.FIRE)

    assertTrue(deadWhenDestroyed)
  }

  @Test
  fun `an invulnerable stack is untouched`() {
    val world = testWorld()
    val stack = world.stackOf(blueprint)
    world.add(stack, StatusEffects(mutableListOf(ActiveStatusEffect(definitionId = 1L, level = 1, remainingSeconds = 10f, shield = HarmShield.ALL))))

    sut.damage(world, stack, 1000, Element.FIRE)

    assertTrue(world.isAlive(stack))
    assertEquals(0, world.get(stack, GroundItemIntegrity::class)!!.lost)
  }

  @Test
  fun `kill loot is untouched while it is protected`() {
    val world = testWorld()
    val stack = world.stackOf(blueprint)
    world.add(stack, LootProtection(ownerAccountId = 1L, remainingSeconds = 6f))

    sut.damage(world, stack, 1000, Element.FIRE)

    assertTrue(world.isAlive(stack))
    assertEquals(0, world.get(stack, GroundItemIntegrity::class)!!.lost)
  }

  /** Inside a system the destroy waits for the end of the tick, so the second hit still finds the entity. */
  @Test
  fun `a stack used up inside a system is destroyed once`() {
    var stack: EntityId = 0L
    val burnTwice = object : System {
      override val phase = Phase.COMBAT
      override val reads: ComponentClassSet = sut.reads
      override val writes: ComponentClassSet = sut.writes

      override fun update(world: World, deltaTime: Float) {
        sut.damage(world, stack, 10, Element.FIRE)
        sut.damage(world, stack, 10, Element.FIRE)
      }
    }
    val world = testWorld(systems = listOf(burnTwice))
    stack = world.stackOf(blueprint)

    world.tick(0.05f)

    assertFalse(world.isAlive(stack))
    assertEquals(listOf(stack), deletionQueue.drainAll())
  }
}
