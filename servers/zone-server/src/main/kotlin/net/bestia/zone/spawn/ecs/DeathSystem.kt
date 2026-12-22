package net.bestia.zone.spawn.ecs

import net.bestia.zone.entity.GameMetrics
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.battle.ecs.exp.Exp
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.battle.ecs.status.Nature
import net.bestia.zone.entity.ecs.EventCreature
import net.bestia.zone.battle.ecs.exp.GainExp
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.persistence.PersistedEntityDeletionQueue
import net.bestia.zone.persistence.Persistent
import net.bestia.zone.util.EntityId
import net.bestia.zone.workexp.ExpLevy
import org.springframework.stereotype.Component as SpringComponent
import net.bestia.zone.ecs.core.update
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.entity.ecs.Living
import net.bestia.zone.battle.ecs.damage.GroundSpill
import net.bestia.zone.battle.ecs.damage.PlayerDeathSystem
import net.bestia.zone.battle.ecs.damage.TakenDamage
import net.bestia.zone.entity.observe.KillObserver
import net.bestia.zone.entity.observe.KillFact
import net.bestia.zone.entity.observe.KillDue

@SpringComponent
class DeathSystem(
  private val experienceGainCalculator: ExperienceGainCalculator,
  private val mobLootSpawner: MobLootSpawner,
  private val deletionQueue: PersistedEntityDeletionQueue,
  private val expSplitter: KillExpSplitter,
  private val lootClaims: KillLootClaims,
  private val notableKills: KillReporter,
  private val spill: GroundSpill,
  private val levies: List<ExpLevy> = emptyList(),
  private val lootChanceModifiers: List<LootChanceModifier> = emptyList(),
  private val killObservers: List<KillObserver> = emptyList(),
  private val metrics: GameMetrics = GameMetrics(),
) : System {
  override val phase = Phase.DEATH
  override val after = setOf(PlayerDeathSystem::class)

  override val reads: ComponentClassSet =
    setOf(
      TakenDamage::class,
      EntityVisual::class,
      Position::class,
      Account::class,
      Persistent::class,
      Living::class,
      Level::class,
      Nature::class,
      EventCreature::class,
      DenMember::class,
    ) + expSplitter.reads + lootClaims.reads + levies.flatMap { it.reads } + lootChanceModifiers.flatMap { it.reads } +
      killObservers.flatMap { it.reads }

  // `Dead` is written rather than read: `bled` is set here, the same way PlayerDeathSystem sets `resolved`.
  override val writes: ComponentClassSet = setOf(Dead::class, Exp::class) + killObservers.flatMap { it.writes }

  override fun update(world: World, deltaTime: Float) {
    world.query(Dead::class).each { entityId ->
      // Before the early return below, because a player bleeds too - and once, because a body lies there for
      // as long as its owner leaves it and this would otherwise deepen every tick.
      val dead = get<Dead>()
      if (!dead.bled && bleeds(world, entityId)) {
        dead.bled = true
        world.get(entityId, Position::class)?.let { spill.bledAt(it.x, it.y) }
      }

      // A player-owned body is not gone for good: it stays where it fell until its owner respawns it,
      // driven by PlayerDeathSystem and RespawnSystem. Skipping it here also stops an
      // owned bestia paying out species EXP and loot when another player kills it - it carries
      // EntityVisual(BESTIA) exactly like the wild version, which is all `bestiaSpeciesOf` looks at. Its own
      // bag drops instead, in BestiaBagDropSystem.
      if (world.has(entityId, Account::class)) {
        return@each
      }

      LOG.debug { "Entity $entityId is dead" }

      assignExp(world, entityId)
      spawnLoot(world, entityId)
      reportKill(world, entityId)

      // A dead entity is gone for good — drop any persisted row so it is not resurrected on reload.
      // The actual DB delete is batched off the tick thread by the persistence sync. Only for an entity
      // that could have a row: a transient one has none, and queueing those spends a growing DELETE ... IN
      // every sync on ids the table never held.
      if (world.has(entityId, Persistent::class)) {
        deletionQueue.enqueue(entityId)
      }

      metrics.died(player = false)
      world.destroy(entityId)
    }
  }

  /** A master has no [Nature] and bleeds like any human. */
  private fun bleeds(world: World, entityId: EntityId): Boolean {
    return world.has(entityId, Living::class) && world.get(entityId, Nature::class)?.leavesBlood != false
  }

  /**
   * Tells the towns nearby, if this was worth telling them about.
   *
   * The position is read *here* rather than inside the deferred block, because the entity is destroyed
   * a few lines below and the deferred work runs long after that. Whether it was notable at all is the
   * reporter's judgement - see [KillReporter].
   */
  private fun reportKill(world: World, entityId: EntityId) {
    val species = world.bestiaSpeciesOf(entityId) ?: return
    val position = world.get(entityId, Position::class)?.toVec3L() ?: return

    world.defer {
      notableKills.report(species, position.x, position.y)
    }
  }

  private fun assignExp(
    world: World,
    entityId: EntityId
  ) {
    val damageDealer = world.get(entityId, TakenDamage::class)?.damagePercentages()
      ?: return

    val species = world.bestiaSpeciesOf(entityId)
      ?: return

    // Read now: the entity is destroyed long before the deferred block below runs.
    val killedAt = world.get(entityId, Position::class)?.toVec3L()
    val killedLevel = world.get(entityId, Level::class)?.level
    val killedBoss = world.get(entityId, Nature::class)?.boss == true
    val killedFor = world.get(entityId, EventCreature::class)
    val killedDen = world.get(entityId, DenMember::class)?.den?.featureId

    // Check which of those are an actual player. Every player bestia has an Account component.
    val attackingPlayerCount = damageDealer.keys
      .mapNotNull { world.get(it, Account::class)?.accountId }
      .distinct()
      .size

    // Deferred so that several kills in one tick add up into one GainExp per recipient.
    world.defer {
      val earnedExp = experienceGainCalculator.calculate(
        species,
        killedLevel,
        damageDealer,
        attackingPlayerCount
      )

      val credits = expSplitter.split(world, killedAt, earnedExp)
      credits.forEach { credit ->
        val kept = credit.masterEntityId
          ?.let { master -> levies.fold(credit.amount) { amount, levy -> levy.levy(world, master, amount) } }
          ?: credit.amount

        if (kept > 0) {
          LOG.debug { "Entity ${credit.entityId} received $kept EXP (of ${credit.amount})" }
          world.update(credit.entityId, { GainExp() }) { exp -> exp.value += kept }
        }
      }

      killedAt?.let {
        val kill = KillFact(species, it, creditedMasters(credits), killedLevel ?: 1, killedBoss, killedFor, killedDen, damageDealer)
        reportToObservers(world, kill)
        tellTheNodesOfTheOthers(world, kill, credits)
      }
    }
  }

  /** Who earns the kill is who earns its EXP, so a party share counts for every member it reaches. */
  private fun creditedMasters(credits: List<KillExpSplitter.ExpCredit>): Set<EntityId> {
    return credits.mapNotNullTo(HashSet()) { it.masterEntityId }
  }

  private fun reportToObservers(world: World, kill: KillFact) {
    if (kill.creditedMasters.isEmpty()) {
      return
    }
    val (onTheMaster, onThePlace) = killObservers.partition { it.countsOnTheMaster }
    onThePlace.forEach { it.onKill(world, kill) }

    val mastersHere = kill.creditedMasters.filterNotTo(HashSet(), world::isGhost)
    if (mastersHere.isNotEmpty()) {
      val killOfThisNode = kill.copy(creditedMasters = mastersHere)
      onTheMaster.forEach { it.onKill(world, killOfThisNode) }
    }
  }

  /**
   * A kill for each who earned it across the border, see `KillsOfOtherNodes`. One per master: a bestia stands
   * for its master only when no copy of the master is here.
   */
  private fun tellTheNodesOfTheOthers(world: World, kill: KillFact, credits: List<KillExpSplitter.ExpCredit>) {
    val toldMasterIds = HashSet<Long>()

    for (credit in credits) {
      val earner = credit.masterEntityId ?: credit.entityId
      if (!world.isGhost(earner)) continue

      val masterId = world.get(earner, Master::class)?.masterId ?: world.get(earner, OwnedBestia::class)?.masterId
      if (masterId == null || toldMasterIds.add(masterId)) world.oweToOwner(earner, KillDue(kill))
    }
  }

  private fun spawnLoot(
    world: World,
    entityId: Long,
  ) {
    val position = world.get(entityId, Position::class)?.toVec3L()
      ?: return

    val species = world.bestiaSpeciesOf(entityId)
      ?: return
    if (isPreyOfABoss(world, entityId)) return

    val loot = world.get(entityId, TakenDamage::class)?.let { lootClaims.of(world, it, position) }
    val chanceFactor = loot
      ?.let { lootChanceModifiers.fold(1.0) { factor, modifier -> factor * modifier.factor(world, it.leadAccount) } }
      ?: 1.0
    val mobLevel = world.get(entityId, Level::class)?.level ?: 1
    mobLootSpawner.spawnLoot(world, species, position, loot, chanceFactor, mobLevel)
  }

  /** A boss eats what it hunts down, so nothing is left to pick up. */
  private fun isPreyOfABoss(world: World, entityId: EntityId): Boolean {
    val killer = world.get(entityId, TakenDamage::class)?.topSource() ?: return false

    return world.get(killer, Nature::class)?.boss == true && !world.has(killer, Account::class)
  }

  /**
   * The species id behind an entity, or null when it is not a bestia at all. Exp and loot are both
   * keyed on the species, and [EntityVisual] carries ids from several catalogues.
   */
  private fun World.bestiaSpeciesOf(entityId: EntityId): Long? =
    get(entityId, EntityVisual::class)?.takeIf { it.kind == VisualKind.BESTIA }?.id

  companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
