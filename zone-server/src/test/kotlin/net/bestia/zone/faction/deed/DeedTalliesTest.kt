package net.bestia.zone.faction.deed

import net.bestia.worldgen.core.Faction
import net.bestia.zone.faction.persistence.DeedTallyRepository
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import kotlin.test.assertEquals

@SpringBootTest
@ActiveProfiles("no-socket", "test")
class DeedTalliesTest {

  @Autowired
  private lateinit var sut: DeedTallies

  @Autowired
  private lateinit var repository: DeedTallyRepository

  @BeforeEach
  fun clean() {
    repository.deleteAll()
  }

  @Test
  fun `deeds of one week and province add up in one row, a new week starts a new one`() {
    sut.add(FactionDeed.RIFT_SEALED, Faction.ETERNITY, province = 3, week = 0, points = 10)
    sut.add(FactionDeed.RIFT_SEALED, Faction.ETERNITY, province = 3, week = 0, points = 10)
    sut.add(FactionDeed.RIFT_SEALED, Faction.ETERNITY, province = 3, week = 1, points = 10)

    val byWeek = repository.findAll().associate { it.week to it.points }
    assertEquals(mapOf(0 to 20L, 1 to 10L), byWeek)
    assertEquals(setOf(Faction.ETERNITY), repository.findAll().map { it.faction }.toSet())
  }

  @Test
  fun `a deed any Order can do is tallied for the Order that did it`() {
    sut.add(FactionDeed.TEMPLE_BUILT, Faction.CHAOS, province = 3, week = 0, points = 50)
    sut.add(FactionDeed.TEMPLE_BUILT, Faction.CIRCLE, province = 3, week = 0, points = 50)

    assertEquals(setOf(Faction.CHAOS, Faction.CIRCLE), repository.findAll().map { it.faction }.toSet())
  }

  @Test
  fun `a contested deed counts more where a rival earned points in the province that week`() {
    sut.addContested(FactionDeed.RIFT_TEMPERED, Faction.CIRCLE, province = 3, week = 0, points = 3, factor = 2)
    sut.add(FactionDeed.RIFT_KINDLED, Faction.CHAOS, province = 3, week = 0, points = 4)
    sut.addContested(FactionDeed.RIFT_TEMPERED, Faction.CIRCLE, province = 3, week = 0, points = 3, factor = 2)

    assertEquals(3L + 6L, repository.findByDeedAndProvinceIndexAndWeek(FactionDeed.RIFT_TEMPERED, 3, 0)?.points)
  }
}
