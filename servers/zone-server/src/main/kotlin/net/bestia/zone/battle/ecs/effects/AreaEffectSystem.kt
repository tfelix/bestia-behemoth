package net.bestia.zone.battle.ecs.effects

import net.bestia.zone.movement.ecs.Facing
import net.bestia.zone.battle.ElementModifier
import net.bestia.zone.battle.Healing
import net.bestia.zone.battle.LineOfSightService
import net.bestia.zone.battle.Element
import net.bestia.zone.battle.Unholy
import kotlin.random.Random
import net.bestia.zone.battle.damage.DamageLanding
import net.bestia.zone.battle.damage.ElementalSpell
import net.bestia.zone.battle.damage.HitKind
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.battle.Sides
import net.bestia.zone.battle.damage.DamageEntitySMSG
import net.bestia.zone.battle.damage.DamageGate
import net.bestia.zone.battle.damage.SkillFxSMSG
import net.bestia.zone.aoi.AoiLayer
import net.bestia.zone.aoi.EntityAOIService
import net.bestia.zone.battle.ecs.damage.IncomingDamage
import net.bestia.zone.battle.ecs.status.Nature
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.battle.status.scripts.Wet
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.ecs.status.IsStatusValueDirty
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.aoi.EntityAudience
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Ungrounded
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component as SpringComponent
import net.bestia.zone.battle.CombatTargetPromotion

/**
 * The one system behind every ground effect, whatever its cadence or duration.
 *
 * Runs [Schedule.EveryTick] and lets each [AreaEffect] keep its own accumulator, rather than each
 * cadence needing a system scheduled at that cadence. A `Schedule.EverySeconds(1.2f)` system could
 * only ever serve effects that tick every 1.2 seconds; here a 1.2s fire patch and a 3s poison cloud
 * are the same code with different numbers, and the finest cadence anything can have is the tick
 * rate rather than a system's own schedule.
 *
 * Runs before [net.bestia.zone.battle.ecs.damage.ReceivedDamageSystem], which drains the [IncomingDamage] this
 * writes.
 */
@SpringComponent
class AreaEffectSystem(
  private val entityAOIService: EntityAOIService,
  private val outMessageProcessor: OutMessageProcessor,
  private val propPromotionService: CombatTargetPromotion,
  private val areaDamageReceiver: AreaDamageReceiver,
  private val mechanicsApplier: AreaMechanicsApplier? = null,
  private val random: Random = Random.Default,
  private val lineOfSight: LineOfSightService = LineOfSightService(),
  private val pieceStrikes: AreaPieceStrikes? = null,
) : System {
  override val phase = Phase.COMBAT

  override val schedule: Schedule = Schedule.EveryTick

  /** [EntityAudience.READS] address the damage message; see [OutMessageProcessor.sendToObserversOf]. */
  override val reads: ComponentClassSet =
    setOf(Position::class, Health::class, Dead::class, StatusEffects::class, Nature::class, Facing::class) +
      EntityAudience.READS +
      DamageGate.READS + Sides.READS + DamageLanding.READS +
      areaDamageReceiver.reads + (pieceStrikes?.reads ?: emptySet())
  /**
   * Includes what `PropPromotionService` adds to a *victim*, not just what this touches on the effect.
   *
   * `SystemScheduler.conflicts()` looks at nothing but these sets, so a system that promotes a prop and does
   * not say so can share a wave with something iterating `Position` or `Health` - and the fact that the
   * promotion happens to entities this system does not own makes no difference to the store being mutated.
   */
  override val writes: ComponentClassSet = setOf(
    AreaEffect::class, IncomingDamage::class,
    Position::class, Ungrounded::class, Health::class, CombatStats::class,
    // A heal closes a bleeding wound: see [Healing].
    StatusEffects::class, IsStatusValueDirty::class
  ) + areaDamageReceiver.writes

  override fun update(world: World, deltaTime: Float) {
    // Collected first: destroying inside the query would mutate what it is iterating.
    var spent: MutableList<EntityId>? = null

    world.query(AreaEffect::class, Position::class).each { id ->
      val effect = get<AreaEffect>()
      val center = get<Position>().toVec3L()

      effect.sinceLastTick += deltaTime
      if (effect.mechanics.drifts) drift(get<Position>(), effect, deltaTime)
      if (effect.mechanics.followsCaster) follow(world, get<Position>(), effect)

      // A while loop rather than an if, so a long frame delivers every tick it swallowed instead of
      // silently dropping them.
      while (effect.sinceLastTick >= effect.tickIntervalSeconds && effect.remainingTicks > 0) {
        effect.sinceLastTick -= effect.tickIntervalSeconds
        effect.remainingTicks--
        applyTick(world, id, effect, center)
      }

      if (effect.remainingTicks <= 0) {
        (spent ?: mutableListOf<EntityId>().also { spent = it }).add(id)
      }
    }

    spent?.forEach { id ->
      LOG.debug { "Area effect $id burnt out" }
      world.destroy(id)
    }
  }

  /** Moves the area by whole tiles as its drift adds up; a fraction waits for the next tick. */
  private fun drift(position: Position, effect: AreaEffect, deltaTime: Float) {
    effect.driftCarryX += effect.mechanics.driftX * deltaTime
    effect.driftCarryY += effect.mechanics.driftY * deltaTime
    val stepX = effect.driftCarryX.toInt()
    val stepY = effect.driftCarryY.toInt()
    if (stepX == 0 && stepY == 0) return

    effect.driftCarryX -= stepX
    effect.driftCarryY -= stepY
    position.x += stepX
    position.y += stepY
  }

  /** An aura carried by its caster: the area stands wherever the caster stands. */
  private fun follow(world: World, position: Position, effect: AreaEffect) {
    val caster = world.get(effect.casterId, Position::class) ?: return
    position.x = caster.x
    position.y = caster.y
    position.z = caster.z
  }

  /** Where this tick's one strike lands, for an area of random strikes; null for one that covers it all. */
  private fun strikeCentre(effect: AreaEffect, center: Vec3L): Vec3L? {
    if (effect.mechanics.strikeRadiusTiles <= 0) return null
    val spread = effect.radiusTiles

    return Vec3L(
      center.x + random.nextLong(-spread, spread + 1),
      center.y + random.nextLong(-spread, spread + 1),
      center.z
    )
  }

  /** A foe outside the kinds and elements an area harms, say anything but undead and demons, is left alone. */
  private fun harms(world: World, effect: AreaEffect, victimId: EntityId): Boolean {
    val mechanics = effect.mechanics
    if (mechanics.foeKinds.isEmpty() && mechanics.foeElements.isEmpty()) return true

    return world.get(victimId, Nature::class)?.kind in mechanics.foeKinds ||
      elementOf(world, victimId).base in mechanics.foeElements
  }

  /** An elemental spell's patch restores a body its element heals, as a bolt of it would. */
  private fun healsOn(world: World, effect: AreaEffect, victimId: EntityId): Boolean {
    return effect.mechanics.landsAsElementalSpell && ElementModifier.heals(effect.element, elementOf(world, victimId))
  }

  private fun heal(world: World, effect: AreaEffect, victimId: EntityId) {
    val restored = Healing.heal(world, victimId, damageOn(world, effect, victimId))

    outMessageProcessor.sendToObserversOf(
      world,
      victimId,
      DamageEntitySMSG(
        entityId = victimId,
        sourceEntityId = effect.casterId,
        attackId = effect.skillId.toInt(),
        div = 1,
        damage = restored,
        skillLevel = effect.skillLevel,
        type = DamageEntitySMSG.DamageType.HEAL
      )
    )
  }

  /** The tick's damage on [victimId], weighed by element when the area asks for it. */
  private fun damageOn(world: World, effect: AreaEffect, victimId: EntityId): Int {
    val mechanics = effect.mechanics
    val element = elementOf(world, victimId)
    if (mechanics.landsAsElementalSpell) {
      val victim = world.get(victimId, CombatStats::class)?.values

      return ElementalSpell.damage(
        effect.damagePerTick.toFloat(), effect.element, element,
        victim?.elementResistance.orEmpty(), victim?.defense?.magicDefense ?: 0,
        victim?.defense?.hardMagicDefense ?: 0, isWet(world, victimId)
      )
    }
    val modifier = if (mechanics.weighsElement) weightOn(world, effect.element, element, victimId) else 1f
    val unholy = mechanics.unholyBonusPercent > 0 && Unholy.isUnholy(world.get(victimId, Nature::class)?.kind, element)
    val bonus = if (unholy) (100 + mechanics.unholyBonusPercent) / 100f else 1f

    return (effect.damagePerTick * modifier * bonus).toInt().coerceAtLeast(0)
  }

  private fun weightOn(world: World, attackElement: Element, victimElement: Element, victimId: EntityId): Float {
    val wet = if (isWet(world, victimId)) Wet.elementWeightOf(attackElement) else 1f

    return ElementModifier.getModifierFloat(attackElement, victimElement) * wet
  }

  private fun isWet(world: World, victimId: EntityId): Boolean {
    return world.get(victimId, StatusEffects::class)?.hasEffect(StatusEffectId.WET.id) ?: false
  }

  private fun elementOf(world: World, victimId: EntityId): Element {
    return world.get(victimId, CombatStats::class)?.values?.elementOverride
      ?: world.get(victimId, Nature::class)?.element
      ?: Element.NORMAL
  }

  private fun isHiding(world: World, victimId: EntityId): Boolean {
    val effects = world.get(victimId, StatusEffects::class) ?: return false

    return effects.hasEffect(StatusEffectId.HIDDEN.id) || effects.hasEffect(StatusEffectId.HIDING.id)
  }

  /** An area limited to undead, say, leaves the living in it alone. */
  private fun touches(world: World, effect: AreaEffect, victimId: EntityId): Boolean {
    val mechanics = effect.mechanics
    if (mechanics.affectsKinds.isEmpty() && mechanics.affectsElements.isEmpty()) return true

    val nature = world.get(victimId, Nature::class) ?: return false
    val element = (world.get(victimId, CombatStats::class)?.values?.elementOverride ?: nature.element).base

    return nature.kind in mechanics.affectsKinds || element in mechanics.affectsElements
  }

  private fun applyTick(world: World, effectEntityId: EntityId, effect: AreaEffect, center: Vec3L) {
    // `size` is the cube's edge and `Cube.collide` is inclusive on the upper bound, so an edge of
    // 2 * radius spans 2 * radius + 1 tiles per axis - a radius of 1 is the 3x3 that was aimed at.
    // AoiLayer.ALL on purpose: statics are in the same index, and a fire that spares the trees is
    // the defect.
    val strike = strikeCentre(effect, center)
    val edge = if (strike != null) effect.mechanics.strikeRadiusTiles * 2L else effect.radiusTiles * 2
    val footprint = effect.footprint
    val origin = strike ?: center
    val inside = LinkedHashSet<EntityId>()
    entityAOIService.forEachInCube(strike ?: center, edge, AoiLayer.ALL) { id, x, y, z ->
      if (footprint != null && !footprint.covers(x, y)) return@forEachInCube
      // An area does not reach round a wall: a fire on one side of it leaves the other side alone.
      if (!lineOfSight.hasLineOfSight(origin.x, origin.y, origin.z, x, y, z)) return@forEachInCube
      inside.add(id)
    }

    pieceStrikes?.strike(world, effect, origin, edge / 2)

    // Deferred for the reason SkillExecutionService.applyResult defers: `World.add` is itself
    // deferred while a system iterates, so staging inline would let two sources landing on one target
    // in the same tick each create their own IncomingDamage component and lose one of them. Inside a deferred
    // block structural changes apply immediately, making the get-or-create below sound.
    world.defer {
      if (strike != null) showStrike(world, effectEntityId, effect, strike)

      for (victimId in inside) {
        if (victimId == effectEntityId) continue
        if (!world.isAlive(victimId)) continue
        if (world.has(victimId, Dead::class)) continue
        // Dug in or hiding: an area passes over it. A cloak does not shield, and the blow reveals the wearer.
        if (isHiding(world, victimId)) continue
        if (!touches(world, effect, victimId)) continue

        mechanicsApplier?.onAnyone(world, victimId, effect)
        if (Sides.areAllied(world, effect.casterId, victimId)) {
          mechanicsApplier?.onAlly(world, victimId, effect, effectEntityId)
          // A ward, a heal or a debuff zone spares its own side. A plain burning patch keeps the damage gate's say.
          if (effect.mechanics != AreaMechanics.NONE) continue
        }
        // Items on the ground have no health, show no number, and weigh the element.
        if (areaDamageReceiver.receive(world, victimId, effect.damagePerTick, effect.element)) continue

        // A static prop has no `Health` until something interacts with it, so without this the `AoiLayer.ALL`
        // above bought nothing and the class note's "a fire that spares the trees is the defect" was an
        // aspiration rather than a description. False means the prop refuses - a felled spire, a mined-out
        // crystal, one not yet regrown - which is the same answer any other unresolvable target gives.
        //
        // Sound *here* specifically because this is inside `world.defer`: structural changes apply immediately
        // in a deferred block, so the `Health` the promotion adds is visible to the check on the next line. In
        // an ordinary system body it would be queued and this would still see nothing.
        // The cube's half diagonal is under two radii, so every prop the query found is within reach.
        if (!propPromotionService.promoteIfNeeded(world, victimId, center, effect.radiusTiles * 2)) continue
        if (!world.has(victimId, Health::class)) continue
        // Asked here as well as at the drain: a burn the drain drops would still be reported to the client.
        if (DamageGate.verdict(world, effect.casterId, victimId, effect.casterAccountId) != DamageGate.Verdict.ADMITTED) continue

        if (!harms(world, effect, victimId)) continue
        mechanicsApplier?.onFoe(world, victimId, effect, center)
        if (healsOn(world, effect, victimId)) {
          heal(world, effect, victimId)
          continue
        }
        val tickDamage = damageOn(world, effect, victimId)
        if (tickDamage == 0) continue

        // A patch is a spell: its blows are weighed like one, by both sides' damage modifiers.
        val kind = HitKind.magic(effect.element)
        val dealt = DamageLanding.weigh(world, effect.casterId, victimId, kind, tickDamage)
        val damage = world.get(victimId, IncomingDamage::class) ?: world.add(victimId, IncomingDamage())
        damage.add(dealt, effect.casterId, kind)
        feedCaster(world, effect, dealt)

        outMessageProcessor.sendToObserversOf(
          world,
          victimId,
          DamageEntitySMSG(
            entityId = victimId,
            sourceEntityId = effect.casterId,
            attackId = effect.skillId.toInt(),
            div = effect.hitsPerTick,
            damage = dealt,
            skillLevel = effect.skillLevel,
            type = DamageEntitySMSG.DamageType.NORMAL
          )
        )
      }
    }
  }

  /** Told to who sees the area, since its caster may be gone by now. */
  private fun showStrike(world: World, effectEntityId: EntityId, effect: AreaEffect, at: Vec3L) {
    outMessageProcessor.sendToObserversOf(
      world,
      effectEntityId,
      SkillFxSMSG(
        sourceEntityId = effect.casterId,
        skillId = effect.skillId,
        skillLevel = effect.skillLevel,
        targetEntityId = null,
        at = at,
        moment = SkillFxSMSG.Moment.STRUCK,
      )
    )
  }

  /** An area with lifesteal heals its caster for its share of what a tick dealt, while the caster still lives. */
  private fun feedCaster(world: World, effect: AreaEffect, dealt: Int) {
    val share = effect.mechanics.lifesteal
    if (share <= 0f) return
    val casterId = effect.casterId
    if (!world.isAlive(casterId) || world.has(casterId, Dead::class)) return

    val amount = (dealt * share).toInt()
    if (amount > 0) Healing.heal(world, casterId, amount)
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
