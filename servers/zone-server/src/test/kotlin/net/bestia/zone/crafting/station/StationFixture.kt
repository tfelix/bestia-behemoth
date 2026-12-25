package net.bestia.zone.crafting.station

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.crafting.Crafters
import net.bestia.zone.crafting.Recipe
import net.bestia.zone.crafting.StarterKit
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.world.anchor.SimulationAnchor
import net.bestia.zone.crafting.RecipeEffect
import net.bestia.zone.crafting.RecipeRegistry
import net.bestia.zone.ecs.core.EcsWorld
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.ecs.CarryCapacity
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.material.ItemMaterial
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.prop.chest.ChestStorages
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.EntityId
import java.time.Instant

/** A workbench of [OWNER] with a stateful registry behind it, and one recipe of two planks for a chair. */
class StationFixture(stationKind: StaticEntityKind = StaticEntityKind.WORKBENCH, burnsOutAt: Instant? = null) {

  val world: EcsWorld = testWorld()

  val recipe = Recipe(
    id = RECIPE, identifier = "CHAIR", effect = RecipeEffect.PRODUCE,
    output = Recipe.ItemStack(CHAIR, 1), inputs = listOf(Recipe.ItemStack(PLANK, 2)),
    requiredSkillId = 10L, requiredSkillLevel = 1, station = stationKind, craftSeconds = 4f, baseSuccessChance = 1f
  )

  val recipes = RecipeRegistry().apply { load(listOf(recipe)) }

  var station = StructureEntry(STATION, stationKind, OWNER, ACCOUNT, Vec3L(0, 0, 0), yaw = 0f, burnsOutAt = burnsOutAt)

  /** The owner's camp chest next to the station; none until a test puts one there with [givenChest]. */
  var chest: StructureEntry? = null
  val chestContents = Inventory(mutableListOf())
  val chests = mockk<ChestStorages>().also {
    every { it.contentsOf(CHEST) } returns chestContents
  }

  /** Answers and records the way the real registry does, minus the database. */
  val structures = mockk<PlayerStructureRegistry>().also { registry ->
    every { registry.of(STATION) } answers { station }
    every { registry.waitingForOwner(any()) } answers {
      listOf(station).filter { it.waitsForOwner && it.ownerMasterId == firstArg<Long>() }
    }
    every { registry.setStationContents(STATION, any(), any()) } answers {
      station = station.copy(queue = secondArg(), held = thirdArg<Map<Long, Int>>().filterValues { it > 0 })
    }
    every { registry.setWorker(STATION, any()) } answers { station = station.copy(workerBestiaId = secondArg()) }
    every { registry.setTakesAnyCrafter(STATION, any()) } answers { station = station.copy(takesAnyCrafter = secondArg()) }
    every { registry.workplaceOf(any()) } answers { station.takeIf { it.workerBestiaId == firstArg<Long>() } }
    every { registry.chestBeside(any()) } answers { chest }
  }

  val crafters = Crafters(StarterKit())
  val connections = ConnectionInfoService()
  val workers = StationWorkers(structures, connections)

  /** One of [OWNER]'s bestias at [at], with an empty bag that carries [maxWeight]. */
  fun givenBestia(at: Vec3L = Vec3L(1, 0, 0), maxWeight: Int = 1000): EntityId {
    return world.createEntity { id ->
      add(id, OwnedBestia(masterId = OWNER, playerBestiaId = PLAYER_BESTIA))
      add(id, Account(ACCOUNT))
      add(id, Position.fromVec3(at))
      add(id, Inventory(mutableListOf()))
      add(id, CarryCapacity(current = 0, max = maxWeight))
      add(id, SimulationAnchor())
    }
  }

  val itemTemplates = mockk<ItemTemplateRegistry>().also { templates ->
    every { templates.templateOf(any()) } answers {
      ItemTemplateRegistry.Template(
        id = firstArg(), baseLevel = 1, weight = 10, stackable = true, maxDurability = 0, material = ItemMaterial.WOOD
      )
    }
  }

  /** The owner's master at [at] with [planks] in a bag that carries [maxWeight]. */
  fun givenOwner(planks: Int, at: Vec3L = Vec3L(1, 0, 0), maxWeight: Int = 1000, masterId: Long = OWNER): EntityId {
    return world.createEntity { id ->
      add(id, Master(masterId = masterId, name = "Joiner"))
      add(id, Account(ACCOUNT))
      add(id, Position.fromVec3(at))
      val items = if (planks > 0) mutableListOf(Inventory.Item(itemId = PLANK, amount = planks, weight = 10)) else mutableListOf()
      add(id, Inventory(items))
      add(id, CarryCapacity(current = 0, max = maxWeight))
    }
  }

  /** A camp chest of the owner's next to the station, holding [planks]. */
  fun givenChest(planks: Int) {
    chest = StructureEntry(CHEST, StaticEntityKind.CHEST, OWNER, ACCOUNT, Vec3L(2, 0, 0), yaw = 0f)
    chestContents.addItem(Inventory.Item(itemId = PLANK, amount = planks, weight = 10))
  }

  fun planksIn(entityId: EntityId): Int {
    return planksIn(world.get(entityId, Inventory::class)!!)
  }

  fun planksIn(inventory: Inventory): Int {
    return inventory.getItems().filter { it.itemId == PLANK }.sumOf { it.amount }
  }

  companion object {
    const val STATION = 7L
    const val OWNER = 42L
    const val ACCOUNT = 4L
    const val RECIPE = 1L
    const val PLANK = 50L
    const val CHAIR = 51L
    const val PLAYER_BESTIA = 13L
    const val CHEST = 8L
  }
}
