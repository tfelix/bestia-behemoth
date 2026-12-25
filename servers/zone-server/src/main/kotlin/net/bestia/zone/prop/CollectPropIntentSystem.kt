package net.bestia.zone.prop

import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.prop.forage.ForagePicking
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.protocol.OperationErrorProto
import net.bestia.zone.battle.ecs.status.LabourLedger
import net.bestia.zone.battle.ecs.status.StaminaConfig
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.item.GatheringExp
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.ecs.ObtainItemIntent
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.ecs.CollectPropIntent
import net.bestia.zone.entity.ecs.Animation
import net.bestia.zone.entity.ecs.Emoting
import net.bestia.zone.entity.ecs.PropPose
import net.bestia.zone.entity.ecs.StaticVisual
import net.bestia.zone.entity.ecs.WorldObjectIdentity
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component as SpringComponent

/**
 * Resolves a [CollectPropIntent]: claims the prop, grants its item, and takes it out of the world.
 *
 * The second of the two ways a static entity is used up. The other is being killed - `PropPromotionService`
 * turns a prop into an ordinary combat entity on the first point of damage and [PropDeathDivergenceSystem]
 * decides what its death meant. Both end in the same place, `WorldObjectDivergenceRegistry.recordDepletion`,
 * and that is what stops them ever both claiming one prop.
 *
 * ### Why the claim works, in one paragraph
 *
 * The tick thread owns the world across the whole tick *including* `applyDeferred`, and a message handler
 * reaches the ECS only between ticks. So every intent attached since the last tick is already applied when
 * this runs, and none can land mid-iteration. Two players who clicked the same
 * crystal are therefore both visited by one pass of this loop: the first passes the divergence check and
 * `recordDepletion` writes the in-memory map **synchronously**, so the second sees it and is refused.
 *
 * Note what would *not* have worked. `world.destroy` and `world.add` both defer while `iterating` is set, so
 * for the second player the prop is still alive and still unmarked - a liveness test or a claim marker
 * component would have granted the item twice. The divergence map is the only state here that changes the
 * instant it is written.
 *
 * ### In the items phase, before death
 *
 * Before [PropDeathDivergenceSystem] (the death phase), so a prop collected and felled in the same tick yields
 * once - that system carries the matching guard. Before `DeathSystem` and `PersistAndRemoveSystem`, because `World.addNow` requires its target alive and the deferred queue is FIFO: running later would let a
 * player who dies in the same tick they collect blow up `applyDeferred` on the tick thread.
 *
 * ### One tick of latency, deliberately
 *
 * The [ObtainItemIntent.CreateItemIntent] added below is deferred like every other add, and
 * `ObtainItemIntentSystem` has already run. So the item lands on the next tick - 50 ms, invisible, and
 * the same shape `LootItemHandler` already has. `CreateItemIntent` is worth that: it brings the carry-weight
 * check, the async persistence, the automatic `InventoryComponentSMSG`, and - the reason it is not worth
 * hand-rolling - the drop-at-your-feet fallback when the item does not fit. A collected crystal can never be
 * destroyed without yielding something, which is why there is no "inventory full" refusal.
 */
@SpringComponent
class CollectPropIntentSystem(
  private val kinds: PropKindRegistry,
  private val divergence: WorldObjectDivergenceRegistry,
  private val removal: PropRemoval,
  private val outMessageProcessor: OutMessageProcessor,
  private val gatheringExp: GatheringExp,
  private val herbs: HerbPicking,
  private val stamina: StaminaConfig = StaminaConfig(),
  private val labour: LabourLedger = LabourLedger(),
  /** Null in a test without forage: a patch then yields its `prop-kinds.yml` item. */
  private val forage: ForagePicking? = null,
) : System {
  override val phase = Phase.ITEMS

  override val reads: ComponentClassSet = setOf(
    Account::class, Position::class, PropPose::class, StaticVisual::class, WorldObjectIdentity::class
  ) + gatheringExp.reads + herbs.reads

  /**
   * [ObtainItemIntent.CreateItemIntent] is declared even though it is added to a *different* entity than the
   * one this system queries - it is what keeps this out of the same scheduler wave as `ObtainItemIntentSystem`.
   * The prop components because a removed prop may leave another in its place.
   */
  override val writes: ComponentClassSet = setOf(
    CollectPropIntent::class, ObtainItemIntent.CreateItemIntent::class, ObtainItemIntent.CreateItemsIntent::class,
    Animation::class, Emoting::class
  ) + PropRemoval.WRITES + gatheringExp.writes

  override fun update(world: World, deltaTime: Float) {
    world.query(CollectPropIntent::class).each { collectorId ->
      val intent = get<CollectPropIntent>()
      collect(world, collectorId, intent)
      world.remove(collectorId, CollectPropIntent::class)
    }
  }

  private fun collect(world: World, collectorId: EntityId, intent: CollectPropIntent) {
    val propId = intent.propEntityId
    val refuse = { code: OperationErrorProto.OpError -> if (!intent.quiet) deny(world, collectorId, code) }

    // Any of these missing means the id names something that is not a live prop: a stale handle from a column
    // that was re-materialised, one already collected or felled this tick, or simply not a prop at all. The
    // client cannot tell those apart, and should not be able to - see COLLECT_TARGET_GONE.
    val pose = world.get(propId, PropPose::class)
    val visual = world.get(propId, StaticVisual::class)
    val identity = world.get(propId, WorldObjectIdentity::class)

    if (pose == null || visual == null || identity == null) {
      return refuse(OperationErrorProto.OpError.COLLECT_TARGET_GONE)
    }

    val spec = kinds.of(visual.kind)
    val collect = spec.collect
      ?: return refuse(OperationErrorProto.OpError.COLLECT_NOT_COLLECTIBLE)

    if (divergence.of(identity.propId) != null) {
      return refuse(OperationErrorProto.OpError.COLLECT_TARGET_GONE)
    }

    // Read off PropPose, not Position. A pristine prop has no Position at all - that is PropPose's whole
    // reason to exist - and promotion adds one without removing the pose. Reading Position would make a
    // crystal collectible only after somebody had already hit it.
    val collectorPosition = world.get(collectorId, Position::class)?.toVec3L()
      ?: return refuse(OperationErrorProto.OpError.COLLECT_TARGET_GONE)

    if (collectorPosition.distance(pose.position) > MAX_COLLECT_RANGE) {
      return refuse(OperationErrorProto.OpError.COLLECT_OUT_OF_RANGE)
    }

    if (!herbs.mayPick(world, collectorId, visual.kind, collect.itemId)) {
      return deny(world, collectorId, OperationErrorProto.OpError.HERB_TOO_RARE)
    }

    // A forage patch yields what its biome grows instead, and only what the picker's Herbalism reaches.
    val foraged = if (visual.kind == StaticEntityKind.FORAGE_PATCH) forage?.pick(world, collectorId, pose.position) else null
    if (foraged != null && foraged.isEmpty()) {
      return deny(world, collectorId, OperationErrorProto.OpError.HERB_TOO_RARE)
    }
    val grants = foraged ?: mapOf(collect.itemId to collect.amount)

    // The claim. Synchronous in memory, which is the whole reason the race above resolves - see the class note.
    // Whether it comes back is the kind's call, which PropRemoval reads.
    removal.removed(world, propId, PropRemoval.Cause.USED_UP)
    val intents = grants.map { (itemId, amount) -> ObtainItemIntent.CreateItemIntent(itemId, amount) }
    world.add(collectorId, intents.singleOrNull() ?: ObtainItemIntent.CreateItemsIntent(intents))
    grants.forEach { (itemId, amount) -> gatheringExp.award(world, collectorId, itemId, amount) }
    labour.record(collectorId, stamina.collectLabourSeconds)
    // Bends down for it, as for a stack off the ground: nothing else says who took the crystal that just vanished.
    Emoting.startPickUp(world, collectorId)

    LOG.debug { "Entity $collectorId collected ${visual.kind} (prop ${identity.propId})" }
  }

  private fun deny(world: World, collectorId: EntityId, code: OperationErrorProto.OpError) {
    val accountId = world.get(collectorId, Account::class)?.accountId ?: return
    outMessageProcessor.sendToPlayer(accountId, OperationErrorSMSG(code))
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }

    /**
     * File-private, and looser than `ObtainItemIntentSystem`'s own `MAX_LOOT_RANGE = 1`, because the two mean
     * different things: a dropped stack lies at your feet, and a crystal is a metre-wide object you stand
     * beside. Two numbers that happen to be lengths are not a shared constant.
     *
     * `Vec3L.distance` is horizontal only and truncates, so this errs lenient and ignores height - consistent
     * with every other range check in the codebase rather than diverging here.
     */
    const val MAX_COLLECT_RANGE = 3L
  }
}
