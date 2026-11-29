package net.bestia.zone.faction.temple

import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.prop.PlayerStructureService
import net.bestia.zone.prop.kit.StructureKitScript
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * The Temple Cornerstone (`items.yml` id 799): a member of an Order puts it down, and its Order raises a temple
 * there. Envoys give one to a member who carries none.
 */
@Component
class TempleCornerstoneKitScript(
  structures: PlayerStructureService,
  config: FactionConfig,
  private val placement: TemplePlacement,
  private val sites: TempleSites,
  private val out: OutMessageProcessor,
) : StructureKitScript(structures, StaticEntityKind.TEMPLE_SITE, (config.temples.buildHours * SECONDS_PER_HOUR).toFloat()) {

  override val itemId = ITEM_ID

  override fun mayBuildAt(world: World, userId: EntityId, at: Vec3L): Boolean {
    val refusal = placement.refusal(world, userId, at) ?: return true

    world.get(userId, Account::class)?.accountId?.let { out.sendToPlayer(it, OperationErrorSMSG(refusal)) }
    return false
  }

  override fun onConstructionBegun(world: World, userId: EntityId, siteId: EntityId) {
    sites.found(world, userId, siteId)
  }

  companion object {
    const val ITEM_ID = 799L
    private const val SECONDS_PER_HOUR = 3600.0
  }
}
