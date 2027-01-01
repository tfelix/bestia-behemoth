package net.bestia.api.rest

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.api.bus.ZoneClient
import net.bestia.bus.contract.BusReply
import net.bestia.bus.contract.ZoneAnswer
import org.junit.jupiter.api.Test

class ParcelControllerTest {

  private val zone = mockk<ZoneClient>()
  private val sut = ParcelController(zone)

  @Test
  fun `a parcel is collected with the key of the call, and without one`() {
    every { zone.ask(1, any(), any()) } returns BusReply.ok("c", ZoneAnswer.PostalDone(refusal = null))
    val order = ParcelController.CollectOrder(playerBestiaId = 2)

    sut.collect(1, 7, 4, "key", order)
    sut.collect(1, 7, 4, null, order)

    verify(exactly = 1) { zone.ask(1, any(), "key") }
    verify(exactly = 1) { zone.ask(1, any(), null) }
  }
}
