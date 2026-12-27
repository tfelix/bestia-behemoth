package net.bestia.zone.postal.courier

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.account.persistence.Master
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.battle.persistence.StatusEffectPersistenceService
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.economy.CommodityItems
import net.bestia.zone.economy.WorldReserve
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.enchant.ActiveItemEnchantment
import net.bestia.zone.item.enchant.ItemEnchantmentId
import net.bestia.zone.item.persistence.Item
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.loot.LootItemEntitySpawner
import net.bestia.zone.item.persistence.ItemContainer
import net.bestia.zone.item.persistence.ItemInstance
import net.bestia.zone.item.persistence.ItemInstanceRepository
import net.bestia.zone.item.persistence.ItemRepository
import net.bestia.zone.postal.office.PostOffices
import net.bestia.zone.postal.parcel.ParcelService
import net.bestia.zone.postal.parcel.RouteDanger
import net.bestia.zone.postal.parcel.ParcelService.Outcome
import net.bestia.zone.postal.persistence.Parcel
import net.bestia.zone.postal.persistence.ParcelRepository
import net.bestia.zone.postal.seal.PostalSeal
import org.junit.jupiter.api.Test
import org.springframework.transaction.TransactionStatus
import org.springframework.transaction.support.TransactionCallback
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Optional
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.SpilledProperty
import net.bestia.zone.util.EntityId

class CourierServiceTest {

  private val now = Instant.parse("2026-11-06T12:00:00Z")

  private val parcels = mockk<ParcelRepository>(relaxed = true)
  private val offices = mockk<PostOffices>().also { offices ->
    every { offices.officeOf(any()) } answers { PostOffices.Office(firstArg(), "Office ${firstArg<Int>()}", 2) }
  }
  private val inventory = mockk<InventoryService>(relaxed = true)
  private val sackTemplate = mockk<Item>(relaxed = true) { every { id } returns SACK }
  private val items = mockk<ItemRepository> { every { findByIdentifier(CourierService.MAIL_SACK) } returns sackTemplate }
  private val reserve = mockk<WorldReserve>(relaxed = true)
  private val readWorld = mockk<World>(relaxed = true)
  private val world = mockk<WorldView>(relaxed = true).also { view ->
    every { view.read<Any?>(any()) } answers { firstArg<World.() -> Any?>().invoke(readWorld) }
  }
  private val transactions = mockk<TransactionTemplate>().also { template ->
    every { template.execute<Any?>(any()) } answers {
      firstArg<TransactionCallback<Any?>>().doInTransaction(mockk<TransactionStatus>(relaxed = true))
    }
  }

  private val masters = mockk<MasterRepository>()
  private val storedEffects = mockk<StatusEffectPersistenceService>(relaxed = true)

  private val itemInstances = mockk<ItemInstanceRepository>(relaxed = true)
  private val parcelService = mockk<ParcelService>(relaxed = true)
  private val lootItems = mockk<LootItemEntitySpawner>(relaxed = true)

  private val routes = mockk<RouteDanger> { every { between(any(), any()) } returns null }

  private val service = CourierService(
    parcels = parcels,
    masters = masters,
    offices = offices,
    inventoryService = inventory,
    itemRepository = items,
    itemInstances = itemInstances,
    lootItems = lootItems,
    commodityItems = mockk<CommodityItems> { every { coinItemId() } returns COIN },
    reserve = reserve,
    parcelService = parcelService,
    statusEffects = mockk(relaxed = true),
    storedEffects = storedEffects,
    world = world,
    transactions = transactions,
    honorableCitizen = mockk { every { levelOf(SENDER) } returns SENDER_HONORABLE_CITIZEN },
    routes = routes,
    clock = Clock.fixed(now, ZoneOffset.UTC),
  )

  private val ashfen = PostOffices.Office(settlement = ASHFEN, name = "Ashfen", level = 2)
  private val ironhill = PostOffices.Office(settlement = IRONHILL, name = "Ironhill", level = 2)
  private val courier = CourierService.Courier(masterId = COURIER, liveEntityId = 77L, freeWeight = 1_000)

  @Test
  fun `the board shows parcels waiting for a courier with its 60 percent, and hides coach-only ones`() {
    val waiting = parcel(fee = 100)
    every { parcels.findByOriginOfficeAndSackInstanceIdIsNullOrderByLatestArrival(ASHFEN) } returns
      listOf(waiting, parcel(coachOnly = true))

    val board = service.routeBoard(ashfen)

    assertEquals(listOf(CourierService.BoardLine(0, "Office $IRONHILL", 200, 60, waiting.latestArrival, 0)), board)
  }

  @Test
  fun `parcels heavier than the courier can carry stay on the board`() {
    every { parcels.findLockedById(1) } returns parcel(weight = 600)
    every { parcels.findLockedById(2) } returns parcel(weight = 600)

    val refused = service.take(courier, ashfen, listOf(1, 2))

    assertEquals(Outcome.Refused(OpError.ROUTE_TOO_HEAVY), refused)
    verify(exactly = 0) { inventory.mintInstanceForOwner(any(), any(), any()) }
  }

  @Test
  fun `a road far above the courier's level stays on the board`() {
    every { parcels.findLockedById(1) } returns parcel(weight = 100)
    every { routes.between(ASHFEN, IRONHILL) } returns RouteDanger.Route(20.0, dangerLevel = courier.level + 11)

    val refused = service.take(courier, ashfen, listOf(1))

    assertEquals(Outcome.Refused(OpError.ROUTE_TOO_DANGEROUS), refused)
  }

  @Test
  fun `a courier picking for itself takes the best load its level allows`() {
    val near = parcel(fee = 100)
    val dangerous = parcel(fee = 500, destination = FAR)
    every { parcels.findByOriginOfficeAndSackInstanceIdIsNullOrderByLatestArrival(ASHFEN) } returns listOf(near, dangerous)
    every { routes.between(ASHFEN, FAR) } returns RouteDanger.Route(90.0, dangerLevel = courier.level + 11)
    every { parcels.findLockedById(0) } returns near
    every { inventory.mintInstanceForOwner(COURIER, null, sackTemplate) } returns ItemInstance(item = sackTemplate, id = 555L)

    assertNull(service.takeBestFor(courier, ashfen))

    assertEquals(555L, near.sackInstanceId)
    assertNull(dangerous.sackInstanceId)
    assertEquals(IRONHILL, service.destinationOfSack(555L))
  }

  @Test
  fun `taken parcels go into one sealed sack that weighs them`() {
    val first = parcel(weight = 200)
    val second = parcel(weight = 300)
    every { parcels.findLockedById(1) } returns first
    every { parcels.findLockedById(2) } returns second
    val sack = ItemInstance(item = sackTemplate, id = 555L)
    every { inventory.mintInstanceForOwner(COURIER, null, sackTemplate) } returns sack

    assertNull(service.take(courier, ashfen, listOf(1, 2)))

    assertEquals(500, sack.heldWeight)
    assertEquals(listOf(ActiveItemEnchantment(ItemEnchantmentId.POSTAL_SEAL, PostalSeal.STRENGTH)), sack.enchantments(now))
    assertTrue(listOf(first, second).all { it.sackInstanceId == 555L && it.courierMasterId == COURIER })
  }

  @Test
  fun `the courier's bag shows the sack's seal at once`() {
    every { parcels.findLockedById(1) } returns parcel(weight = 200)
    every { inventory.mintInstanceForOwner(COURIER, null, sackTemplate) } returns ItemInstance(item = sackTemplate, id = 555L)
    val bag = Inventory(mutableListOf())
    val live = mockk<World>(relaxed = true) { every { get(courier.liveEntityId, Inventory::class) } returns bag }
    every { world.modify<Any?>(courier.liveEntityId, any()) } answers {
      secondArg<World.(EntityId) -> Any?>().invoke(live, firstArg())
    }

    service.take(courier, ashfen, listOf(1))

    assertEquals(listOf(seal), bag.getItems().single().enchantments)
  }

  @Test
  fun `parcels to two offices do not share a sack`() {
    every { parcels.findLockedById(1) } returns parcel()
    every { parcels.findLockedById(2) } returns parcel(destination = 99)

    assertEquals(Outcome.Refused(OpError.REQUEST_REFUSED), service.take(courier, ashfen, listOf(1, 2)))
  }

  @Test
  fun `a delivery pays the courier 60 percent out of the reserve and the parcels arrive now`() {
    val carried = parcel(fee = 100).also { it.sackInstanceId = 555L; it.courierMasterId = COURIER }
    every { parcels.findByCourierMasterIdAndDestinationOffice(COURIER, IRONHILL) } returns listOf(carried)

    val delivery = service.deliver(courier, ironhill)

    assertEquals(CourierService.Delivery(parcels = 1, pay = 60), delivery)
    assertTrue(carried.hasArrived(now))
    verify { inventory.destroyInstance(COURIER, 555L) }
    verify { inventory.grantToOwner(COURIER, null, COIN, 60) }
    verify { reserve.charge(60.0, CoinSource.COURIER) }
  }

  @Test
  fun `a courier with nothing for this office is paid nothing`() {
    every { parcels.findByCourierMasterIdAndDestinationOffice(COURIER, IRONHILL) } returns emptyList()

    assertNull(service.deliver(courier, ironhill))
  }

  @Test
  fun `a courier past the deadline loses the sack and is struck off, even when away`() {
    val late = parcel().also { it.sackInstanceId = 555L; it.courierMasterId = COURIER; it.latestArrival = now }
    every { parcels.findByCourierMasterIdIsNotNullAndLatestArrivalLessThanEqual(now) } returns listOf(late)
    every { masters.findById(COURIER) } returns Optional.of(mockk<Master> { every { entityId } returns 77L })
    every { world.modify<Any?>(77L, any()) } returns null

    service.strikeOffLate()

    verify { inventory.destroyInstance(COURIER, 555L) }
    verify { storedEffects.seed(77L, StatusEffectId.STRUCK_OFF) }
    assertNull(late.courierMasterId)
    assertTrue(late.hasArrived(now))
  }

  @Test
  fun `the late parcels of a deleted courier go on, and the other couriers are struck off`() {
    val ofDeleted = parcel().also { it.sackInstanceId = 444L; it.courierMasterId = DELETED; it.latestArrival = now }
    val late = parcel().also { it.sackInstanceId = 555L; it.courierMasterId = COURIER; it.latestArrival = now }
    every { parcels.findByCourierMasterIdIsNotNullAndLatestArrivalLessThanEqual(now) } answers {
      listOf(ofDeleted, late).filter { it.courierMasterId != null }
    }
    every { masters.findById(DELETED) } returns Optional.empty()
    every { masters.findById(COURIER) } returns Optional.of(mockk<Master> { every { entityId } returns 77L })
    every { world.modify<Any?>(77L, any()) } returns null

    service.strikeOffLate()

    assertNull(ofDeleted.sackInstanceId)
    assertNull(late.sackInstanceId)
    verify { storedEffects.seed(77L, StatusEffectId.STRUCK_OFF) }
  }

  @Test
  fun `a killed courier's sack falls sealed, and nobody carries its parcels until it is picked up`() {
    val carried = parcel().also { it.sackInstanceId = 555L; it.courierMasterId = COURIER }
    val sack = ItemInstance(item = sackTemplate, id = 555L, heldWeight = 300).also { it.enchant(seal) }
    every { inventory.removeNamedFromOwner(COURIER, null, SACK, 1, 555L, null) } returns ItemContainer.RemovedItem(555L, sack)
    every { parcels.findBySackInstanceId(555L) } returns listOf(carried)

    service.dropSacks(COURIER, listOf(555L), Vec3L(1, 2, 3))

    assertNull(carried.courierMasterId)
    verify {
      lootItems.spawnLootItem(any(), SACK, 1, Vec3L(1, 2, 3), 555L, enchantments = listOf(seal), heldWeight = 300)
    }
  }

  @Test
  fun `a sack the seal sent back puts its parcels on the board again, still due when they were`() {
    val fallen = parcel().also { it.sackInstanceId = 555L }
    every { parcels.findBySackInstanceId(555L) } returns listOf(fallen)

    service.returnToBoard(555L)

    assertTrue(fallen.isOnBoard(now))
    verify { itemInstances.deleteById(555L) }
  }

  @Test
  fun `whoever picks up a fallen sack carries it now`() {
    val fallen = parcel().also { it.sackInstanceId = 555L }
    every { parcels.findBySackInstanceId(555L) } returns listOf(fallen)

    service.takeOver(555L, courierMasterId = 9L)

    assertEquals(9L, fallen.courierMasterId)
  }

  @Test
  fun `a broken seal spills the goods as stolen mail of the sender and pays each sender back the fee`() {
    val apple = mockk<Item>(relaxed = true) { every { id } returns APPLE; every { baseLevel } returns 3 }
    val robbed = parcel(fee = 40).also { it.sackInstanceId = 555L; it.container.addStackable(apple, 4, null) }
    every { parcels.findBySackInstanceId(555L) } returns listOf(robbed)
    every { items.findById(COIN) } returns Optional.of(mockk(relaxed = true))

    service.spill(555L, Vec3L(1, 2, 3))

    verify { lootItems.spawnLootItem(any(), APPLE, 4, Vec3L(1, 2, 3), 0L, provenance = null, itemLevel = 3) }
    verify { readWorld.add(any(), SpilledProperty(3, ownerHonorableCitizen = SENDER_HONORABLE_CITIZEN)) }
    verify { parcelService.postInstant(SENDER, CourierService.POST, any()) }
    verify { reserve.charge(40.0, CoinSource.FREIGHT) }
    verify { parcels.delete(robbed) }
    verify { itemInstances.deleteById(555L) }
  }

  private val seal = ActiveItemEnchantment(ItemEnchantmentId.POSTAL_SEAL, PostalSeal.STRENGTH)

  private fun parcel(
    weight: Int = 200,
    fee: Long = 40,
    coachOnly: Boolean = false,
    destination: Int = IRONHILL,
  ): Parcel {
    return Parcel(
      senderMasterId = SENDER, senderName = "Torvald", recipientMasterId = 4, originOffice = ASHFEN,
      destinationOffice = destination, weightUnits = weight, freightFee = fee, coachOnly = coachOnly,
      sentAt = now, latestArrival = now.plusSeconds(3600),
    )
  }

  private companion object {
    const val SENDER = 3L
    const val SENDER_HONORABLE_CITIZEN = 2
    const val COIN = 43L
    const val APPLE = 4L
    const val SACK = 100L
    const val COURIER = 8L
    const val DELETED = 404L
    const val ASHFEN = 1
    const val IRONHILL = 2
    const val FAR = 3
  }
}
