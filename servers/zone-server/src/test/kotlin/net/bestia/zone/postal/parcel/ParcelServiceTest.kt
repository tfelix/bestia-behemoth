package net.bestia.zone.postal.parcel

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.account.persistence.Master
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.economy.CommodityItems
import net.bestia.zone.economy.WorldReserve
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.persistence.ContainerSlot
import net.bestia.zone.item.persistence.Item
import net.bestia.zone.item.persistence.ItemContainer
import net.bestia.zone.postal.office.PostOffices
import net.bestia.zone.postal.parcel.ParcelService.Outcome
import net.bestia.zone.postal.persistence.Parcel
import net.bestia.zone.postal.persistence.ParcelRepository
import org.junit.jupiter.api.Test
import org.springframework.context.ApplicationEventPublisher
import org.springframework.transaction.TransactionStatus
import org.springframework.transaction.support.TransactionCallback
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Optional
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The parcel rules that do not need a world: weight, timing, where a parcel may be collected, and expiry. */
class ParcelServiceTest {

  private val now = Instant.parse("2026-11-05T12:00:00Z")

  private val parcels = mockk<ParcelRepository>(relaxed = true)
  private val masters = mockk<MasterRepository>()
  private val offices = mockk<PostOffices>()
  private val roads = mockk<RoadDistance>()
  private val inventory = mockk<InventoryService>(relaxed = true)
  private val reserve = mockk<WorldReserve>(relaxed = true)
  private val world = mockk<WorldView>().also { view ->
    every { view.read<Any?>(any()) } answers { firstArg<World.() -> Any?>().invoke(mockk()) }
    every { view.modify<Any?>(any(), any()) } returns null
  }
  private val transactions = mockk<TransactionTemplate>().also { template ->
    every { template.execute<Any?>(any()) } answers {
      firstArg<TransactionCallback<Any?>>().doInTransaction(mockk<TransactionStatus>(relaxed = true))
    }
  }

  private val service = ParcelService(
    parcels, masters, offices, roads, inventory, mockk<CommodityItems> { every { coinItemId() } returns COIN },
    world, reserve, mockk<ApplicationEventPublisher>(relaxed = true), transactions,
    Clock.fixed(now, ZoneOffset.UTC),
  )

  private val ashfen = PostOffices.Office(settlement = 1, name = "Ashfen", level = 2)

  init {
    every { masters.findByName("Mira") } returns mockk<Master> {
      every { id } returns RECIPIENT
      every { name } returns "Mira"
      every { homePostOffice } returns 2
      every { homeSettlementName } returns "Ironhill"
    }
    every { offices.homeOf(2, "Ironhill") } returns 2
    every { offices.officeOf(any()) } answers { PostOffices.Office(firstArg(), "Office ${firstArg<Int>()}", 2) }
    every { roads.km(1, 2) } returns 20.0
    every { masters.findById(SENDER) } returns Optional.of(mockk<Master> {
      every { id } returns SENDER
      every { name } returns "Torvald"
      every { homePostOffice } returns 9
      every { homeSettlementName } returns "Ashfen"
    })
    every { masters.findById(GONE) } returns Optional.empty()
    every { offices.homeOf(9, "Ashfen") } returns 9
    every { roads.km(1, 9) } returns 5.0
  }

  private fun goods(weight: Int, amount: Int = 1) = listOf(ParcelService.Goods(APPLE, 0L, amount, weight, null))

  @Test
  fun `a parcel over 10 kg is refused`() {
    val outcome = service.quote(ashfen, "Mira", goods(weight = Freight.MAX_WEIGHT_UNITS + 1))

    assertEquals(Outcome.Refused(OpError.PARCEL_TOO_HEAVY), outcome)
  }

  @Test
  fun `gold that no pile can hold is refused, also when only the fees push it over`() {
    val overflowing = 9_100_000_185_724_681_841L

    for (gold in listOf(overflowing, -1L, Int.MAX_VALUE.toLong())) {
      val outcome = service.quote(ashfen, "Mira", goods(weight = 100), gold)

      assertEquals(Outcome.Refused(OpError.REQUEST_REFUSED), outcome, "$gold coins")
    }
  }

  @Test
  fun `a parcel arrives by the coach after next plus its time on the road`() {
    val quote = assertIs<Outcome.Quoted>(service.quote(ashfen, "Mira", goods(weight = 100, amount = 2))).quote

    assertEquals(400L, quote.fee)
    assertEquals(CoachTimetable.latestArrival(2, 20.0, now), quote.latestArrival)
  }

  @Test
  fun `a parcel to the office it is handed in at arrives at once`() {
    every { offices.homeOf(2, "Ironhill") } returns 1
    every { roads.km(1, 1) } returns 0.0

    val quote = assertIs<Outcome.Quoted>(service.quote(ashfen, "Mira", goods(weight = 100))).quote

    assertEquals(now, quote.latestArrival)
  }

  @Test
  fun `a parcel on the road cannot be collected`() {
    every { parcels.findLockedById(7) } returns parcel(latestArrival = now.plusSeconds(60))

    val refusal = service.collect(ParcelService.Customer(RECIPIENT, 99L), ashfen, 7, emptyList(), freeWeight = 1000)

    assertEquals(OpError.PARCEL_NOT_ARRIVED, refusal?.code)
  }

  @Test
  fun `a parcel is collected only near the office it went to`() {
    every { parcels.findLockedById(7) } returns parcel(latestArrival = now, destination = 5)
    every { offices.kmBetween(1, 5) } returns ParcelService.COLLECT_RANGE_KM + 1

    val refusal = service.collect(ParcelService.Customer(RECIPIENT, 99L), ashfen, 7, emptyList(), freeWeight = 1000)

    assertEquals(Outcome.Refused(OpError.PARCEL_NOT_HERE, listOf("Office 5")), refusal)
    verify(exactly = 0) { inventory.moveFromEscrow(any(), any()) }
  }

  @Test
  fun `only the lines that still fit are taken, and the parcel stays with the rest`() {
    val parcel = parcel(latestArrival = now, goods = holding(line(id = 1, weight = 800), line(id = 2, weight = 100)))
    every { parcels.findLockedById(7) } returns parcel

    val refusal = service.collect(ParcelService.Customer(RECIPIENT, 99L), ashfen, 7, emptyList(), freeWeight = 500)

    assertEquals(null, refusal)
    verify { inventory.moveSlotsFromEscrow(parcel.container, listOf(2L), RECIPIENT, null) }
    verify(exactly = 0) { parcels.delete(any()) }
  }

  @Test
  fun `a bag that takes nothing more is told so`() {
    val parcel = parcel(latestArrival = now, goods = holding(line(id = 1, weight = 800)))
    every { parcels.findLockedById(7) } returns parcel

    val refusal = service.collect(ParcelService.Customer(RECIPIENT, 99L), ashfen, 7, listOf(1L), freeWeight = 500)

    assertEquals(OpError.PARCEL_BAG_FULL, refusal?.code)
  }

  @Test
  fun `gold alone goes as a post note, at once and for the note fee only`() {
    val sent = slot<Parcel>()
    every { inventory.consumeAll(SENDER, listOf(COIN to 1_015)) } returns true
    every { parcels.save(capture(sent)) } answers { sent.captured }

    val outcome = service.send(ParcelService.Customer(SENDER, 98L), ashfen, "Mira", emptyList(), false, gold = 1_000)

    val quote = assertIs<Outcome.Quoted>(outcome).quote
    assertEquals(0L, quote.fee)
    assertEquals(15L, quote.noteFee)
    assertEquals(now, sent.captured.latestArrival)
    assertTrue(sent.captured.collectAnywhere)
    verify { inventory.grantInto(sent.captured.container, COIN, 1_000) }
    verify { reserve.charge(-15.0, CoinSource.POST_NOTE) }
  }

  @Test
  fun `gold with goods rides with the parcel and pays freight and note fee`() {
    every { inventory.consumeAll(SENDER, listOf(COIN to 200 + 500 + 8)) } returns true
    every { inventory.moveToEscrow(any(), any(), any(), any(), any(), any()) } returns mockk(relaxed = true)
    every { parcels.save(any()) } answers { firstArg() }

    val outcome = service.send(ParcelService.Customer(SENDER, 98L), ashfen, "Mira", goods(weight = 100), false, gold = 500)

    assertEquals(200L, assertIs<Outcome.Quoted>(outcome).quote.fee)
    verify { reserve.charge(-200.0, CoinSource.FREIGHT) }
    verify { reserve.charge(-8.0, CoinSource.POST_NOTE) }
  }

  @Test
  fun `coin as a pile among the goods is refused`() {
    val coins = listOf(ParcelService.Goods(COIN, 0L, 50, 0, null))

    val outcome = service.send(ParcelService.Customer(SENDER, 98L), ashfen, "Mira", coins, false)

    assertEquals(Outcome.Refused(OpError.REQUEST_REFUSED), outcome)
  }

  @Test
  fun `cash on delivery is paid before the first item and goes on to the sender as a note`() {
    val parcel = parcel(latestArrival = now, goods = holding(line(id = 1, weight = 100))).also { it.codPrice = 1_000 }
    every { parcels.findLockedById(7) } returns parcel
    every { masters.findById(RECIPIENT) } returns Optional.of(mockk<Master> {
      every { id } returns RECIPIENT
      every { name } returns "Mira"
    })
    every { inventory.consumeAll(RECIPIENT, listOf(COIN to 1_000)) } returns true
    val note = slot<Parcel>()
    every { parcels.save(capture(note)) } answers { note.captured }

    val refusal = service.collect(ParcelService.Customer(RECIPIENT, 99L), ashfen, 7, emptyList(), freeWeight = 1000)

    assertEquals(null, refusal)
    assertTrue(parcel.codPaid)
    assertEquals(SENDER, note.captured.recipientMasterId)
    verify { inventory.grantInto(note.captured.container, COIN, 1_000 - 15) }
    verify { reserve.charge(-15.0, CoinSource.POST_NOTE) }
  }

  @Test
  fun `a bag that cannot pay on delivery takes nothing`() {
    val parcel = parcel(latestArrival = now, goods = holding(line(id = 1, weight = 100))).also { it.codPrice = 1_000 }
    every { parcels.findLockedById(7) } returns parcel
    every { inventory.consumeAll(RECIPIENT, any()) } returns false

    val refusal = service.collect(ParcelService.Customer(RECIPIENT, 99L), ashfen, 7, emptyList(), freeWeight = 1000)

    assertEquals(Outcome.Refused(OpError.PARCEL_CANNOT_PAY, listOf("1000")), refusal)
    verify(exactly = 0) { inventory.moveSlotsFromEscrow(any(), any(), any(), any()) }
  }

  @Test
  fun `a parcel waiting far away is forwarded to this office for a fee`() {
    val parcel = parcel(latestArrival = now, destination = 5, goods = holding(line(id = 1, weight = 100)))
    every { parcels.findLockedById(7) } returns parcel
    every { offices.kmBetween(1, 5) } returns ParcelService.COLLECT_RANGE_KM + 1
    every { roads.km(5, 1) } returns 20.0
    every { inventory.consumeAll(RECIPIENT, listOf(COIN to 200)) } returns true

    val outcome = service.forward(ParcelService.Customer(RECIPIENT, 99L), ashfen, 7, confirm = true)

    assertEquals(200L, assertIs<Outcome.Quoted>(outcome).quote.fee)
    assertEquals(5, parcel.originOffice)
    assertEquals(1, parcel.destinationOffice)
    assertEquals(CoachTimetable.latestArrival(2, 20.0, now), parcel.latestArrival)
    verify { reserve.charge(-200.0, CoinSource.FREIGHT) }
  }

  @Test
  fun `a forward is only quoted until it is confirmed`() {
    val parcel = parcel(latestArrival = now, destination = 5, goods = holding(line(id = 1, weight = 100)))
    every { parcels.findLockedById(7) } returns parcel
    every { offices.kmBetween(1, 5) } returns ParcelService.COLLECT_RANGE_KM + 1
    every { roads.km(5, 1) } returns 20.0

    service.forward(ParcelService.Customer(RECIPIENT, 99L), ashfen, 7, confirm = false)

    assertEquals(5, parcel.destinationOffice)
    verify(exactly = 0) { inventory.consumeAll(any(), any()) }
  }

  @Test
  fun `an uncollected parcel goes back to its sender after ten days`() {
    val parcel = expiring(sender = SENDER)

    service.expireUncollected()

    assertEquals(SENDER, parcel.recipientMasterId)
    assertEquals(9, parcel.destinationOffice)
    assertTrue(parcel.returning)
    verify(exactly = 0) { parcels.delete(any()) }
  }

  @Test
  fun `mail the post sent is lost after ten days and its coins go back to the reserve`() {
    val parcel = expiring(sender = Parcel.FROM_THE_POST)
    every { inventory.destroyEscrow(parcel.container) } returns listOf(coins(250))

    service.expireUncollected()

    verify { parcels.delete(parcel) }
    verify { reserve.charge(-250.0, CoinSource.MAIL_LOST) }
  }

  @Test
  fun `a returned parcel left again is lost`() {
    val parcel = expiring(sender = SENDER).also { it.returning = true }

    service.expireUncollected()

    verify { inventory.destroyEscrow(parcel.container) }
    verify { parcels.delete(parcel) }
  }

  @Test
  fun `a parcel whose sender is gone is lost instead of going back`() {
    val parcel = expiring(sender = GONE)

    service.expireUncollected()

    verify { parcels.delete(parcel) }
  }

  @Test
  fun `mail to a deleted master is lost and its coins go back to the reserve`() {
    every { inventory.destroyEscrow(any()) } returns listOf(coins(250))

    service.postInstant(GONE, "Auction House") { }

    verify(exactly = 0) { parcels.save(any()) }
    verify { reserve.charge(-250.0, CoinSource.MAIL_LOST) }
  }

  @Test
  fun `a parcel to a deleted master arrives without news of it`() {
    val parcel = parcel(latestArrival = now).also { it.recipientMasterId = GONE }
    every { parcels.findByAnnouncedFalseAndLatestArrivalLessThanEqual(now) } returns listOf(parcel)
    every { parcels.findLockedById(parcel.id) } returns parcel

    service.announceArrivals()

    assertTrue(parcel.announced)
  }

  @Test
  fun `mail the post sent cannot be refused`() {
    every { parcels.findLockedById(7) } returns parcel(latestArrival = now, sender = Parcel.FROM_THE_POST)

    val refusal = service.refuse(ParcelService.Customer(RECIPIENT, 99L), 7)

    assertEquals(OpError.REQUEST_REFUSED, refusal?.code)
  }

  private fun expiring(sender: Long): Parcel {
    val parcel = parcel(latestArrival = now.minus(ParcelService.KEPT_FOR).minusSeconds(1), sender = sender)
    every { parcels.findBySackInstanceIdIsNullAndLatestArrivalLessThan(now.minus(ParcelService.KEPT_FOR)) } returns
      listOf(parcel)
    every { parcels.findLockedById(parcel.id) } returns parcel

    return parcel
  }

  private fun line(id: Long, weight: Int) = mockk<ContainerSlot> {
    every { this@mockk.id } returns id
    every { this@mockk.weight } returns weight
    every { amount } returns 1
    every { isFree } returns true
  }

  private fun coins(amount: Int) = ItemContainer.DetachedItem(mockk<Item> { every { id } returns COIN }, amount, null)

  private fun holding(vararg lines: ContainerSlot) = mockk<ItemContainer> { every { slots } returns lines.toList() }

  private fun parcel(
    latestArrival: Instant,
    destination: Int = 1,
    sender: Long = SENDER,
    goods: ItemContainer = ItemContainer(ItemContainer.Type.MAIL),
  ): Parcel {
    return Parcel(
      senderMasterId = sender, senderName = "Torvald", recipientMasterId = RECIPIENT, originOffice = 9,
      destinationOffice = destination, weightUnits = 100, freightFee = 10, coachOnly = false, sentAt = now,
      latestArrival = latestArrival, container = goods,
    )
  }

  private companion object {
    const val COIN = 43L
    const val APPLE = 4L
    const val RECIPIENT = 10L
    const val SENDER = 3L
    const val GONE = 4L
  }
}
