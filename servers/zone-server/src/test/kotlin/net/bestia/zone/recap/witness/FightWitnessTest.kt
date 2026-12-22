package net.bestia.zone.recap.witness

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.observe.KillFact
import net.bestia.zone.gamelog.GameEvent
import net.bestia.zone.gamelog.GameEventKind
import net.bestia.zone.gamelog.GameLog
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Master
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FightWitnessTest {

  private val recorded = mutableListOf<GameEvent>()
  private val gameLog = mockk<GameLog> { every { record(capture(recorded)) } returns Unit }
  private val catalogue = mockk<BestiaCatalogue> {
    every { find(BLOB)?.worldBoss } returns false
    every { find(TITAN)?.worldBoss } returns true
  }
  private val world = mockk<World> {
    every { get(10, Master::class) } returns mockk { every { masterId } returns 1 }
    every { get(20, Master::class) } returns mockk { every { masterId } returns 2 }
    every { get(30, Master::class) } returns null
  }
  private val witness = FightWitness(catalogue, gameLog)

  private fun killOf(species: Long): KillFact {
    return KillFact(species, Vec3L(1, 2, 3), creditedMasters = setOf(10, 20, 30), level = 7, boss = false)
  }

  @Test
  fun `a kill is written down for every master who earned it`() {
    witness.onKill(world, killOf(BLOB))

    assertEquals(listOf(GameEventKind.KILL to 1L, GameEventKind.KILL to 2L), recorded.map { it.kind to it.masterId })
    assertEquals(listOf("$BLOB", 7L, Vec3L(1, 2, 3)), recorded.first().let { listOf(it.subject, it.amount, it.at) })
  }

  @Test
  fun `everybody who took part in the fall of a world boss is remembered`() {
    witness.onKill(world, killOf(TITAN))

    assertEquals(listOf(1L, 2L), recorded.filter { it.kind == GameEventKind.WORLD_BOSS_SLAIN }.map { it.masterId })
  }

  private companion object {
    const val BLOB = 44L
    const val TITAN = 45L
  }
}
