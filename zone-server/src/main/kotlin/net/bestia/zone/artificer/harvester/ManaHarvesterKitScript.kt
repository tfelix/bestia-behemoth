package net.bestia.zone.artificer.harvester

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.PlayerStructureService
import net.bestia.zone.prop.kit.StructureKitScript
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * The Mana Harvester Kit (`items.yml` id 809), made with Mana Harvester 1. It goes up in the wild as well as in a
 * town, and a master runs as many harvesters as their Mana Harvester level allows: one, and one more at 4, 7 and 10.
 * A harvester still being built counts, so two kits put down at once cannot slip past the limit.
 */
@Component
class ManaHarvesterKitScript(
  structures: PlayerStructureService,
  private val registry: PlayerStructureRegistry,
  private val skill: ManaHarvesterSkill,
  private val outMessageProcessor: OutMessageProcessor,
) : StructureKitScript(structures, StaticEntityKind.MANA_HARVESTER, BUILD_SECONDS) {

  override val itemId = 809L

  override fun mayBuildAt(world: World, userId: EntityId, at: Vec3L): Boolean {
    val masterId = world.get(userId, Master::class)?.masterId ?: return false
    val allowed = ManaHarvesterSkill.harvestersAllowedAt(skill.levelOf(world.get(userId, KnownSkills::class)))
    val running = registry.all().count { it.kind == StaticEntityKind.MANA_HARVESTER && it.ownerMasterId == masterId }
    if (running < allowed) return true

    world.get(userId, Account::class)?.accountId?.let {
      outMessageProcessor.sendToPlayer(it, OperationErrorSMSG(OpError.HARVESTER_LIMIT, listOf(allowed.toString())))
    }
    return false
  }

  private companion object {
    /** Coils wound round a vessel on a stone foot: longer than a carving table. */
    const val BUILD_SECONDS = 45f
  }
}
