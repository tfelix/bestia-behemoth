package net.bestia.zone.faction.temple

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import net.bestia.worldgen.core.Faction
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.quest.ObjectiveKind
import net.bestia.zone.quest.ObjectiveScope
import net.bestia.zone.quest.QuestDraft
import net.bestia.zone.quest.QuestOrigin
import net.bestia.zone.quest.QuestService
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals

class TemplePhasesTest {

  private val drafts = slot<QuestDraft>()
  private val quests = mockk<QuestService> { every { create(capture(drafts)) } returns mockk { every { id } returns 77L } }
  private val items = mockk<ItemTemplateRegistry> {
    every { idOf("cut_stone") } returns 10L
    every { idOf("plank") } returns 11L
    every { idOf("unknown_thing") } returns null
  }
  private val config = FactionConfig(temples = FactionConfig.Temples(phases = listOf(mapOf("cut_stone" to 200, "plank" to 120, "unknown_thing" to 5))))
  private val sut = TemplePhases(quests, items, config)

  @Test
  fun `each delivered phase unlocks its share of the work`() {
    assertEquals(listOf(0f, 1f), listOf(0, 1).map { sut.capOf(it) })
  }

  @Test
  fun `a phase is a shared Order quest asking at the temple for every material the catalogue knows`() {
    val temple = Temple(40L, Faction.CHAOS, 4, Vec3L(1, 2, 3), 5L, Instant.EPOCH, Instant.EPOCH)

    assertEquals(77L, sut.open(temple, phase = 0))

    val draft = drafts.captured
    assertEquals(QuestOrigin.ORDER, draft.origin)
    assertEquals(listOf(10L to 200, 11L to 120), draft.objectives.map { it.itemId to it.required })
    assertEquals(setOf(ObjectiveKind.BRING to ObjectiveScope.SHARED), draft.objectives.map { it.kind to it.scope }.toSet())
    assertEquals(setOf(WorldTarget.temple(40L)), draft.objectives.map { it.target }.toSet())
  }
}
