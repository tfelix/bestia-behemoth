package net.bestia.zone.townsfolk.rumour

import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.townsfolk.knowledge.ChronicleNames
import net.bestia.zone.townsfolk.knowledge.Knowledge
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.SettlementSiteIndex
import net.bestia.zone.worldboss.agenda.WorldBossNews
import org.springframework.stereotype.Component

/** What the townsfolk tell each other about the raids of a world boss: in the town itself and around it. */
@Component
class WorldBossRumours(
  private val rumours: RumourService,
  private val sites: SettlementSiteIndex,
  private val worldService: WorldService,
  private val world: WorldView,
) : WorldBossNews {

  override fun marchesOn(settlement: Int) {
    tell(RumourKind.BOSS_MARCHES, settlement)
  }

  override fun raided(settlement: Int) {
    tell(RumourKind.BOSS_RAIDED, settlement)
  }

  override fun drivenOff(settlement: Int) {
    tell(RumourKind.BOSS_DRIVEN_OFF, settlement)
  }

  private fun tell(kind: RumourKind, settlement: Int) {
    val town = Knowledge.Slot.Name(nameOf(settlement))

    world.post {
      val at = sites.siteOf(settlement)?.centre ?: return@post
      rumours.retract(RumourKind.BOSS_MARCHES) { it[TOWN] == town }
      rumours.tell(townsAround(at), kind, mapOf(TOWN to town))
    }
  }

  private fun townsAround(at: Vec2d): List<Int> {
    val metres = worldService.config.voxelSize

    return rumours.settlementsNear((at.x / metres).toLong(), (at.y / metres).toLong(), STRENGTH)
  }

  private fun nameOf(settlement: Int): String {
    return ChronicleNames.placeOf(worldService.generated.world.chronicle, settlement) ?: "#$settlement"
  }

  private companion object {
    const val TOWN = "town"

    /** As far as any news travels, so that those who might help hear of it. */
    const val STRENGTH = 1.0
  }
}
