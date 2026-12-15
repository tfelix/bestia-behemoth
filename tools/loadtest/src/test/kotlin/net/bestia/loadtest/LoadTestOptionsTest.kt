package net.bestia.loadtest

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LoadTestOptionsTest {

  @Test
  fun `options replace the defaults they name`() {
    val options = LoadTestOptions.parse(arrayOf("--steps=0,10,20", "--behaviour=idle", "--zone-pid=4711"))

    assertEquals(listOf(0, 10, 20), options.steps)
    assertEquals(LoadTestOptions.Behaviour.IDLE, options.behaviour)
    assertEquals(4711L, options.zonePid)
    assertEquals(8090, options.port)
  }

  @Test
  fun `an unknown option is refused`() {
    assertFailsWith<IllegalArgumentException> { LoadTestOptions.parse(arrayOf("--players=5")) }
  }
}
