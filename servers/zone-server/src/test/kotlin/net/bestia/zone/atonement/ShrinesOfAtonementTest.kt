package net.bestia.zone.atonement

import net.bestia.zone.cluster.OwnedCells
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.atonement.AtonementShrines
import net.bestia.worldgen.core.WorldConfig
import net.bestia.worldgen.pipeline.GeneratedWorld
import net.bestia.worldgen.pipeline.TestWorlds
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.PropKindRegistry
import net.bestia.zone.script.ecs.ScriptComponent
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ShrinesOfAtonementTest {

  private val statusEffects = mockk<StatusEffectService>()
  private val world = testWorld()

  private val worldService = mockk<WorldService>().also {
    every { it.generated } returns generated
  }

  private val shrines = ShrinesOfAtonement(worldService, PropKindRegistry().also { it.load() }, statusEffects, OwnedCells(mockk()))

  init {
    every {
      statusEffects.applyEffect(any(), any(), any<StatusEffectId>(), any(), any(), any(), any(), any())
    } returns true
  }

  @Test
  fun `every shrine of the world stands as an invulnerable entity with its script`() {
    shrines.raiseAll(world)

    val raised = HashMap<Int, EntityId>()
    world.each(ShrineOfAtonement::class) { id, shrine -> raised[shrine.index] = id }

    val placed = AtonementShrines.of(generated)
    assertTrue(placed.isNotEmpty(), "the test world holds no shrine")
    assertEquals(placed.map { it.index }.toSet(), raised.keys)

    for (shrine in placed) {
      val id = raised.getValue(shrine.index)
      val position = world.get(id, Position::class)!!
      assertEquals(shrine.x.toLong() to shrine.y.toLong(), position.x to position.y)
      assertEquals(EntityVisual(VisualKind.STRUCTURE, StaticEntityKind.ATONEMENT_SHRINE.ordinal.toLong()), world.get(id, EntityVisual::class))
      assertEquals(AtonementShrineScript::class.simpleName, world.get(id, ScriptComponent::class)?.scriptId)
      verify { statusEffects.applyEffect(any(), id, StatusEffectId.INVULNERABLE, 1, any(), any(), any(), any()) }
    }
  }

  private companion object {
    val generated: GeneratedWorld
      get() = TestWorlds.get(WorldConfig(seed = 3L, widthCells = 128, heightCells = 128))
  }
}
