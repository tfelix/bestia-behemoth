package net.bestia.zone.cartography.tile

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class TileStoreTest {

  @TempDir
  lateinit var root: File

  private val tile = TileId(3, 1, 2)

  @Test
  fun `a new world does not see the old world's tiles, and evicts them`() {
    val old = TileStore(root, MapWorldKey("old"))
    old.write(tile, byteArrayOf(1))

    val new = TileStore(root, MapWorldKey("new"))
    assertFalse(new.has(tile))
    new.write(tile, byteArrayOf(2))

    assertEquals(1, new.evictOtherWorlds())
    assertFalse(old.has(tile))
    assertTrue(new.has(tile))
  }
}
