package net.bestia.zone.pantheon

import io.mockk.mockk
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.status.StatusEffectDefinitionRegistry
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.battle.status.StatusEffectScriptRegistry
import net.bestia.zone.boot.StatusEffectImporterBootRunner
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.pantheon.blessing.FortuneBlessing
import net.bestia.zone.pantheon.blessing.InsightBlessing
import net.bestia.zone.pantheon.blessing.PatronBlessing
import net.bestia.zone.pantheon.blessing.ValorBlessing
import net.bestia.zone.pantheon.blessing.VigorBlessing
import net.bestia.zone.pantheon.blessing.WardBlessing
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FeastLaurelScriptTest {

  private val statusEffects = StatusEffectService(
    StatusEffectDefinitionRegistry().also { StatusEffectImporterBootRunner(it).run() },
    StatusEffectScriptRegistry(listOf(ValorBlessing(), VigorBlessing(), InsightBlessing(), FortuneBlessing(), WardBlessing())),
  )
  private val world = testWorld()

  @Test
  fun `a laurel gives its theme's feast blessing for a Bestia week`() {
    val master = world.createEntity { id -> add(id, StatusEffects()) }

    assertTrue(FeastLaurelScript(LAUREL, BlessingTheme.WARD, statusEffects).execute(world, master, mockk(relaxed = true)))

    val blessing = world.get(master, StatusEffects::class)!!.activeEffects.single { it.definitionId == StatusEffectId.WARD_BLESSING.id }
    assertEquals(PatronBlessing.FEAST_LEVEL, blessing.level)
    assertEquals(FeastLaurelScript.WEEK_SECONDS.toFloat(), blessing.remainingSeconds, 1f)
  }

  private companion object {
    const val LAUREL = 833L
  }
}
