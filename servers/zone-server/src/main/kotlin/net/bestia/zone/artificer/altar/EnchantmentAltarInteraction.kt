package net.bestia.zone.artificer.altar

import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.crafting.CraftingService
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.PlayerStructureIdentity
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.prop.PlayerStructureService
import net.bestia.zone.prop.PropInteraction
import net.bestia.zone.script.ScriptArgKeys
import net.bestia.zone.script.ScriptArgs
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * A click on an Enchantment Altar opens the crafting window on its bindings. The window's buttons click it again
 * with an [ScriptArgKeys.ACTION]: bind a known enchantment into an item from the bag, or call one's binding off.
 */
@Component
class EnchantmentAltarInteraction(
  private val crafting: CraftingService,
  private val connections: ConnectionInfoService,
  private val bindings: BindingJobs,
  private val asyncJobs: AsyncJobExecutor,
) : PropInteraction {

  override val kind = StaticEntityKind.ENCHANTMENT_ALTAR
  override val checksReachItself = true

  override fun interact(world: World, actorId: EntityId, propId: EntityId): OpError? {
    return interact(world, actorId, propId, ScriptArgs.of())
  }

  override fun interact(world: World, actorId: EntityId, propId: EntityId, args: ScriptArgs): OpError? {
    val structureId = world.get(propId, PlayerStructureIdentity::class)?.structureId ?: return null
    val accountId = world.get(actorId, Account::class)?.accountId ?: return null
    val action = args.text(ScriptArgKeys.ACTION)
    if (action != null && !isAtAltar(world, actorId, propId)) return OpError.CRAFT_NOT_POSSIBLE

    val masterEntityId = connections.getSelectedMasterEntityId(accountId)
    val masterId = connections.getMasterId(accountId)
    when (action) {
      BIND -> {
        val recipeId = args.long(ScriptArgKeys.RECIPE_ID) ?: return null
        val uniqueId = args.long(ScriptArgKeys.TARGET_ITEM) ?: return null
        bindings.start(world, masterEntityId, structureId, recipeId, uniqueId)?.let { return it }
      }
      CALL_OFF -> asyncJobs.submit(masterId) { bindings.callOff(masterId, structureId) }
    }

    // After the change, which runs on the same master's job key, so the window shows its result.
    crafting.openAtStructure(world, actorId, masterEntityId, structureId, stationEntityId = propId)

    return null
  }

  private fun isAtAltar(world: World, actorId: EntityId, altarId: EntityId): Boolean {
    val actorAt = world.get(actorId, Position::class)?.toVec3L() ?: return false
    val altarAt = world.get(altarId, Position::class)?.toVec3L() ?: return false

    return actorAt.distance(altarAt) <= PlayerStructureService.RANGE_TILES
  }

  companion object {
    const val BIND = "bindEnchantment"
    const val CALL_OFF = "callOffBinding"
  }
}
