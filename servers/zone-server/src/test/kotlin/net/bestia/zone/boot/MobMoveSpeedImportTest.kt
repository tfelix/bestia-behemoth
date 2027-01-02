package net.bestia.zone.boot

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.climate.WeatherKind
import net.bestia.zone.battle.BestiaKind
import net.bestia.zone.bestia.GoreStyle
import net.bestia.zone.bestia.persistence.Bestia
import net.bestia.zone.bestia.persistence.BestiaRepository
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MobMoveSpeedImportTest {

  private val saved = mutableListOf<Bestia>()
  private val bestiaRepository = mockk<BestiaRepository>(relaxed = true) {
    every { save(capture(saved)) } answers { firstArg() }
  }
  private val importer = MobImporterBootRunner(
    mockk(relaxed = true) { every { findByIdentifier(any()) } returns null },
    mockk { every { findAll() } returns emptyList() },
    mockk(relaxed = true),
    bestiaRepository,
  )

  @Test
  fun `a new species gets the speed of its file`() {
    every { bestiaRepository.findAll() } returns emptyList()

    importer.import()

    assertEquals(2.0f, saved.single { it.identifier == "bogsnail" }.moveSpeed)
    assertEquals(6.0f, saved.single { it.identifier == "stormstrider" }.moveSpeed)
  }

  @Test
  fun `a speed changed in the file replaces the stored one`() {
    every { bestiaRepository.findAll() } returns emptyList()
    importer.import()
    val stored = saved.toList()
    val bogsnail = stored.single { it.identifier == "bogsnail" }.apply { moveSpeed = 5f }
    saved.clear()
    every { bestiaRepository.findAll() } returnsMany listOf(stored, emptyList())

    val result = importer.import()

    assertEquals(1, result.updated)
    assertEquals(2.0f, bogsnail.moveSpeed)
    verify { bestiaRepository.save(bogsnail) }
  }

  @Test
  fun `weather tastes are stored in one fixed order`() {
    every { bestiaRepository.findAll() } returns emptyList()

    importer.import()

    val tastes = saved.flatMap { listOf(it.weatherLikes, it.weatherDislikes) }.map { it.split(',') }.filter { it.size > 1 }
    assertTrue(tastes.size > 10, "only ${tastes.size} species name several kinds of weather")
    assertEquals(tastes.map { names -> names.sortedBy { WeatherKind.valueOf(it) } }, tastes)
  }

  @Test
  fun `a species that stands still for good is refused`() {
    assertThrows<IllegalArgumentException> { dto(moveSpeed = 0f) }
  }

  private fun dto(moveSpeed: Float): MobImporterBootRunner.MobYmlDto {
    return MobImporterBootRunner.MobYmlDto(
      id = 1, identifier = "rat", levelMin = 1, levelMax = 3, health = 10, mana = 5, experience = 4,
      loot = emptyList(), kind = BestiaKind.BEAST, gore = GoreStyle.FLESH, name = "Rat", moveSpeed = moveSpeed
    )
  }
}
