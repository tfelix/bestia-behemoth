package net.bestia.zone.ai.ecs

import net.bestia.zone.ai.domain.bestia.GuildStorageDrops
import net.bestia.zone.ai.domain.bestia.NamedPlace
import net.bestia.zone.ai.profile.AiConfig
import net.bestia.zone.ai.profile.BestiaJob
import net.bestia.zone.ai.profile.TransportRoute
import net.bestia.zone.bestia.diary.BestiaHappened
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.item.care.TestBagCare.BREAD
import net.bestia.zone.item.ecs.CarryCapacity
import net.bestia.zone.item.ecs.ChestStorage
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** A bestia under TRANSPORT orders carrying goods along its route from one of its master's chests to another. */
class CarrierTest {

  private lateinit var ai: AiPipelineFixture

  private val mineAt = Vec3L(4, 0, 0)
  private val campAt = Vec3L(-14, 0, 0)

  private var mine: EntityId = 0
  private var camp: EntityId = 0

  @BeforeEach
  fun setup() {
    ai = AiPipelineFixture()
    mine = chestPlace(FROM_PLACE, MINE_CHEST, "Mine", mineAt)
    camp = chestPlace(TO_PLACE, CAMP_CHEST, "Camp", campAt)
  }

  private fun chestPlace(placeId: Long, structureId: Long, name: String, at: Vec3L): EntityId {
    ai.places[placeId] = NamedPlace(placeId, MASTER, name, NamedPlace.Kind.CHEST, at, 0, chestStructureId = structureId)
    return ai.spawnChest(at, structureId, MASTER)
  }

  private fun carrier(route: TransportRoute = route(), capacity: Int = 10): EntityId {
    val id = ai.spawnMob("passive_wanderer", Vec3L(0, 0, 0), orders = AiConfig(BestiaJob.TRANSPORT, route = route))
    ai.world.add(id, OwnedBestia(masterId = MASTER, playerBestiaId = id))
    ai.world.add(id, Inventory(mutableListOf()))
    ai.world.add(id, CarryCapacity(0, capacity))
    return id
  }

  private fun route(
    leaveWhen: TransportRoute.LeaveWhen = TransportRoute.LeaveWhen.ANY,
    keepItemId: Long? = null,
    keepAmount: Int = 0,
  ): TransportRoute {
    return TransportRoute(FROM_PLACE, TO_PLACE, keepItemId = keepItemId, keepAmount = keepAmount, leaveWhen = leaveWhen)
  }

  private fun put(chest: EntityId, itemId: Long, amount: Int) {
    ai.world.getOrThrow(chest, Inventory::class).addItem(Inventory.Item(itemId, amount, weight = 1))
  }

  private fun itemsIn(id: EntityId): Map<Long, Int> {
    return ai.world.getOrThrow(id, Inventory::class).getItems().groupBy { it.itemId }.mapValues { (_, piles) -> piles.sumOf { it.amount } }
  }

  @Test
  fun `a carrier takes the ore from the mine chest to the camp chest`() {
    put(mine, ORE, 6)
    carrier()

    ai.tickUntil(describe = { "the camp holds ${itemsIn(camp)}" }) { itemsIn(camp)[ORE] == 6 }

    assertNull(itemsIn(mine)[ORE])
    val told = ai.told.filter { it.kind == BestiaHappened.Kind.DELIVERED }
    assertEquals(listOf("Camp"), told.map { it.place })
    assertEquals(mapOf("item_$ORE" to 6), told.single().items)
  }

  @Test
  fun `it takes no more than it can carry, and comes back for the rest`() {
    put(mine, ORE, 15)
    carrier(capacity = 10)

    ai.tickUntil(describe = { "the camp holds ${itemsIn(camp)}" }) { itemsIn(camp)[ORE] == 15 }
  }

  @Test
  fun `told to wait for a full load it leaves the mine chest alone until one waits`() {
    put(mine, ORE, 4)
    val id = carrier(route(leaveWhen = TransportRoute.LeaveWhen.FULL_LOAD), capacity = 10)

    repeat(20 * 15) {
      ai.tick()
      assertNotEquals("LoadUp", ai.goalNameOf(id), "it set off for half a load")
    }

    put(mine, ORE, 6)
    ai.tickUntil(describe = { "the camp holds ${itemsIn(camp)}" }) { itemsIn(camp)[ORE] == 10 }
  }

  @Test
  fun `it brings food back for itself, and bread to keep ten at the mine`() {
    put(mine, ORE, 2)
    put(mine, BREAD, 4)
    put(camp, BREAD, 20)
    val id = carrier(route(keepItemId = BREAD, keepAmount = 10))

    ai.tickUntil(describe = { "the mine holds ${itemsIn(mine)}, it carries ${itemsIn(id)}" }) { itemsIn(mine)[BREAD] == 10 }

    assertEquals(3, itemsIn(id)[BREAD], "it kept a few meals for itself")
    assertEquals(2, itemsIn(camp)[ORE])
  }

  @Test
  fun `the bread it keeps at the mine is never carried away`() {
    put(mine, BREAD, 4)
    val id = carrier(route(keepItemId = BREAD, keepAmount = 4))

    ai.tick(times = 20 * 20)

    assertEquals(4, itemsIn(mine)[BREAD])
    assertNotEquals("LoadUp", ai.goalNameOf(id))
  }

  @Test
  fun `a full camp chest stops it, and the master hears why once`() {
    repeat(ChestStorage.SLOTS) { put(camp, 1000L + it, 1) }
    put(mine, ORE, 3)
    carrier()

    ai.tick(times = 20 * 30)

    assertEquals(3, itemsIn(mine)[ORE] ?: 0, "it set off although the camp takes nothing")
    assertEquals(listOf("TO_FULL"), ai.told.filter { it.kind == BestiaHappened.Kind.WORK_PAUSED }.map { it.reason })
  }

  @Test
  fun `a route whose chest is gone stops it, and the master hears why once`() {
    ai.places.remove(TO_PLACE)
    carrier()

    ai.tick(times = 20 * 10)

    assertEquals(listOf("NO_ROUTE"), ai.told.filter { it.kind == BestiaHappened.Kind.WORK_PAUSED }.map { it.reason })
  }

  @Test
  fun `a carrier hands the ore in at a steward of the guild`() {
    ai.guildStanding = GuildStorageDrops.Standing.ALLOWED
    ai.guildSteward = GuildStorageDrops.Steward(entityId = 999, position = Vec3L(-12, 4, 0))
    put(mine, ORE, 5)
    carrier(TransportRoute(FROM_PLACE, toGuildStorage = true, leaveWhen = TransportRoute.LeaveWhen.ANY))

    ai.tickUntil(describe = { "the guild holds ${ai.guildStorage.getItems().map { it.itemId to it.amount }}" }) {
      ai.guildStorage.getItems().sumOf { if (it.itemId == ORE) it.amount else 0 } == 5
    }

    assertEquals(listOf("GUILD_STORAGE"), ai.told.filter { it.kind == BestiaHappened.Kind.DELIVERED }.map { it.place })
  }

  @Test
  fun `a guild that refuses it stops it, told once, and one still looked up tells nothing`() {
    put(mine, ORE, 5)
    ai.guildStanding = GuildStorageDrops.Standing.UNKNOWN
    carrier(TransportRoute(FROM_PLACE, toGuildStorage = true, leaveWhen = TransportRoute.LeaveWhen.ANY))
    ai.tick(times = 20 * 10)
    assertEquals(emptyList<String>(), ai.told.map { it.reason })

    ai.guildStanding = GuildStorageDrops.Standing.REFUSED
    ai.tick(times = 20 * 10)

    assertEquals(listOf("GUILD_REFUSED"), ai.told.filter { it.kind == BestiaHappened.Kind.WORK_PAUSED }.map { it.reason })
    assertEquals(5, itemsIn(mine)[ORE])
  }

  @Test
  fun `a route needs both ends, and keeps an amount only of a named item`() {
    assertEquals(false, TransportRoute(fromPlaceId = 1).isSet)
    assertEquals(true, TransportRoute(fromPlaceId = 1, toGuildStorage = true).isSet)
    assertEquals(false, TransportRoute(keepAmount = 5).isValid)
    assertEquals(false, TransportRoute(toPlaceId = 2, toGuildStorage = true).isValid)
  }

  private companion object {
    const val MASTER = 7L
    const val FROM_PLACE = 1L
    const val TO_PLACE = 2L
    const val MINE_CHEST = 501L
    const val CAMP_CHEST = 502L
    const val ORE = 59L
  }
}
