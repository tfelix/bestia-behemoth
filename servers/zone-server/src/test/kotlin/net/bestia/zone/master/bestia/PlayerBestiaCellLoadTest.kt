package net.bestia.zone.master.bestia

import net.bestia.zone.account.persistence.PlayerBestiaRepository
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.geometry.CellSet
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Reads the bestias the scenario fixture created; it changes nothing. */
@SpringBootTest
@ActiveProfiles("no-socket", "test")
class PlayerBestiaCellLoadTest {

  @Autowired
  private lateinit var spawner: PlayerBestiaEntitySpawner

  @Autowired
  private lateinit var playerBestiaRepository: PlayerBestiaRepository

  @Autowired
  private lateinit var worldCells: WorldCells

  @Test
  fun `the cells together hold every bestia once, each in the cell of its position`() {
    val idsByCell = playerBestiaRepository.findPlacesInWorld()
      .groupBy({ worldCells.of(it.position) }, { it.playerBestiaId })
    assertTrue(idsByCell.isNotEmpty(), "the fixture has bestias in the world")

    for ((cell, ids) in idsByCell) {
      assertEquals(ids.toSet(), idsOf(CellSet.Of(setOf(cell))), "cell $cell")
    }
    assertEquals(idsByCell.values.flatten().toSet(), idsOf(CellSet.All))
  }

  @Test
  fun `a cell where no bestia stands loads none`() {
    val used = playerBestiaRepository.findPlacesInWorld().mapTo(HashSet()) { worldCells.of(it.position) }
    val empty = generateSequence(0) { it + 1 }.first { it !in used }

    assertEquals(emptySet(), idsOf(CellSet.Of(setOf(empty))))
  }

  private fun idsOf(cells: CellSet): Set<Long> {
    return spawner.loadWithin(cells).mapTo(HashSet()) { it.row.id }
  }
}
