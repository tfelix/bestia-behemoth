package net.bestia.zone.faction.temple

import net.bestia.zone.gamelog.GameEvent
import net.bestia.zone.gamelog.GameEventKind
import net.bestia.zone.gamelog.GameLog
import net.bestia.zone.item.ecs.BagTakes
import net.bestia.zone.cluster.CellLoader
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.geometry.CellStore
import net.bestia.zone.persistence.Rehydration
import net.bestia.zone.cluster.OwnedCells
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.casting.plagiarism.SkillListPush
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.status.CombatValues
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.PlayerStructureIdentity
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.FactionService
import net.bestia.zone.faction.deed.FactionDeed
import net.bestia.zone.faction.deed.FactionDeeds
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.FactionOwned
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OrderNpc
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.PlayerStructureService
import net.bestia.zone.prop.ecs.construction.ConstructionSite
import net.bestia.zone.prop.ecs.construction.ProgressCap
import net.bestia.zone.quest.QuestService
import net.bestia.zone.quest.QuestStatus
import net.bestia.zone.script.ecs.ScriptComponent
import net.bestia.zone.townsfolk.knowledge.Knowledge
import net.bestia.zone.townsfolk.rumour.RumourKind
import net.bestia.zone.townsfolk.rumour.RumourService
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration

/**
 * The temple sites the Orders build. A site is a player structure, so the construction slice stores and restores
 * it; this keeps it its Order's, opens its material phases, takes what members bring, and lets it crumble when nobody
 * works on it. Tick thread only; the quests are written off it.
 */
@Component
class TempleSites(
  private val temples: TempleRegistry,
  private val npcs: TempleNpcs,
  private val guards: TempleGuards,
  private val placement: TemplePlacement,
  private val phases: TemplePhases,
  private val deliveries: TempleDeliveries,
  private val quests: QuestService,
  private val factions: FactionService,
  private val skillLists: SkillListPush,
  private val deeds: FactionDeeds,
  private val rumours: RumourService,
  private val structures: PlayerStructureRegistry,
  private val worldService: WorldService,
  private val jobs: AsyncJobExecutor,
  private val view: WorldView,
  private val config: FactionConfig,
  private val ownedCells: OwnedCells,
  private val clock: Clock = Clock.systemUTC(),
  private val gameLog: GameLog = GameLog.SILENT,
) : CellLoader, CellStore {

  /** A Cornerstone just went down at [siteId]: the site is its builder's Order's from now on. */
  fun found(world: World, builder: EntityId, siteId: EntityId, citadel: Boolean = false) {
    val faction = world.get(builder, FactionMembership::class)?.faction ?: return
    val masterId = world.get(builder, Master::class)?.masterId ?: return
    val structureId = world.get(siteId, PlayerStructureIdentity::class)?.structureId ?: return
    val at = structures.of(structureId)?.position ?: return
    val province = placement.provinceOf(at) ?: return

    world.add(siteId, FactionOwned(faction))
    world.add(siteId, ProgressCap(phases.capOf(0)))
    val now = clock.instant()
    val temple = Temple(structureId, faction, province, at, masterId, now, now, citadel = citadel)
    temples.put(temple)
    openPhase(temple, 0)
    tellTownsfolk(temple)
    LOG.info { "Master $masterId laid a Cornerstone of $faction at $at in province $province" }
  }

  /**
   * A member clicks its Order's site while carrying what the open phase asks for: the click hands it over.
   * @return false when the click is no delivery, so it starts or stops the building as on any site.
   */
  fun offerMaterials(world: World, memberId: EntityId, siteId: EntityId): Boolean {
    val structureId = world.get(siteId, PlayerStructureIdentity::class)?.structureId ?: return false
    val temple = temples.of(structureId) ?: return false
    val questId = temple.questId ?: return false
    if (world.get(memberId, FactionMembership::class)?.faction != temple.faction) {
      return false
    }
    val masterId = world.get(memberId, Master::class)?.masterId ?: return false
    if (!isInReach(world, memberId, siteId)) {
      return false
    }
    val carried = looseOf(world, memberId, phases.materialsOf(temple.phasesDelivered, temple.citadel).keys)
    if (carried.isEmpty()) {
      return false
    }

    jobs.submit(masterId) {
      val delivery = deliveries.deliver(masterId, questId, carried) ?: return@submit
      view.post { settle(this, memberId, structureId, delivery) }
    }
    return true
  }

  /** The last of the work is done: the site goes, and the temple stands, whole. */
  fun stand(world: World, siteEntityId: EntityId, structureId: Long) {
    val temple = temples.of(structureId) ?: return
    world.destroy(siteEntityId)
    removeStructure(structureId)

    val standing = temple.copy(standing = true, questId = null)
    temples.put(standing)
    raise(world, standing)
    deeds.credit(FactionDeed.TEMPLE_BUILT, temple.provinceIndex, temple.faction)
    val built = if (standing.citadel) GameEventKind.CITADEL_BUILT else GameEventKind.TEMPLE_BUILT
    gameLog.record(GameEvent(built, null, subject = standing.faction.name, at = standing.at))
    tellTownsfolk(standing)
    if (standing.citadel) {
      skillListsOfOrder(world, standing)
    }
    LOG.info { "The temple of ${temple.faction} at ${temple.at} stands" }
  }

  /** The temple of [member]'s Order it stands at, if any; with [citadelOnly], only its citadel counts. */
  fun ownTempleAt(world: World, member: EntityId, citadelOnly: Boolean = false): Temple? {
    val faction = world.get(member, FactionMembership::class)?.faction ?: return null
    val at = world.get(member, Position::class)?.toVec3L() ?: return null

    var found: Temple? = null
    world.query(StandingTemple::class, Position::class).each { _ ->
      val temple = temples.of(get<StandingTemple>().siteStructureId)
      if (temple != null && temple.faction == faction && (!citadelOnly || temple.citadel) && get<Position>().toVec3L().distance(at) <= config.temples.reachTiles) {
        found = temple
      }
    }
    return found
  }

  /** Boot only: a temple entity is not stored, it is raised again from its record. */
  fun raiseAll(world: World) {
    read(ownedCells.current()).into(world)
  }

  /** The temples are asked on the tick: the registry is changed there. */
  override fun read(cells: CellSet): Rehydration {
    return Rehydration { world ->
      temples.all().filter { it.standing && ownedCells.owns(it.at, cells) }.forEach { raise(world, it) }
    }
  }

  /** The people and guards left with the cell. They have not fallen, so nothing may count them as lost. */
  override fun unload(cells: CellSet) {
    for (temple in temples.all().filter { ownedCells.owns(it.at, cells) }) {
      npcs.forget(temple.siteStructureId)
      guards.forget(temple.siteStructureId)
    }
  }

  /** Boot only, after the construction sites are back: a site's Order and cap are not part of the structure row. */
  fun restoreOwners(world: World) {
    for (temple in temples.all().filterNot { it.standing }) {
      val siteId = siteEntityOf(world, temple.siteStructureId) ?: continue
      world.add(siteId, FactionOwned(temple.faction))
      world.add(siteId, ProgressCap(phases.capOf(temple.phasesDelivered)))
    }
  }

  /** A site that was destroyed, or that nobody worked on or brought materials to for too long, is gone. */
  fun expire(world: World) {
    val now = clock.instant()
    val idleLimit = Duration.ofHours(config.temples.siteIdleHours)

    // Another node's site is not judged: its structure is not loaded here, so it would look destroyed.
    for (temple in temples.all().filter { !it.standing && ownedCells.owns(it.at) }) {
      val structure = structures.of(temple.siteStructureId)
      val siteId = structure?.let { siteEntityOf(world, it.id) }
      val isWorked = siteId?.let { world.get(it, ConstructionSite::class)?.active } == true

      when {
        isWorked -> temples.put(temple.copy(siteWorkedAt = now))
        structure != null && temple.siteWorkedAt.plus(idleLimit) > now -> Unit
        else -> crumble(world, temple, siteId)
      }
    }
  }

  /** The bag follows the database, the giver gains rank, and a completed phase lets the work go further. */
  private fun settle(world: World, memberId: EntityId, structureId: Long, delivery: TempleDeliveries.Delivery) {
    delivery.given.forEach { (itemId, units) -> BagTakes.take(world, memberId, itemId, units) }
    val units = delivery.given.values.sum()
    factions.addRankPoints(world, memberId, units * config.temples.rankPointsPerUnit)

    val temple = temples.of(structureId) ?: return
    val delivered = if (delivery.phaseComplete) temple.phasesDelivered + 1 else temple.phasesDelivered
    val next = temple.copy(siteWorkedAt = clock.instant(), phasesDelivered = delivered, questId = temple.questId.takeUnless { delivery.phaseComplete })
    temples.put(next)
    if (!delivery.phaseComplete) {
      return
    }

    siteEntityOf(world, structureId)?.let { world.add(it, ProgressCap(phases.capOf(delivered))) }
    tellTownsfolk(next)
    if (delivered < phases.count) {
      openPhase(next, delivered)
    }
    LOG.info { "The temple of ${temple.faction} at ${temple.at} has $delivered of ${phases.count} phases" }
  }

  /** The quest is written off the tick; the temple learns its id back on it. */
  private fun openPhase(temple: Temple, phase: Int) {
    jobs.submit(JOB_KEY) {
      val questId = phases.open(temple, phase)
      view.post { temples.of(temple.siteStructureId)?.let { temples.put(it.copy(questId = questId)) } }
    }
  }

  private fun tellTownsfolk(temple: Temple) {
    rumours.post(
      RumourKind.TEMPLE_RISING, temple.at.x, temple.at.y, RUMOUR_STRENGTH,
      slots = mapOf(ORDER_SLOT to Knowledge.Slot.Name(temple.faction.label)),
    )
  }

  /** The temple, the people serving at it and its guards. */
  private fun raise(world: World, temple: Temple) {
    val maxHp = maxHpOf(temple)
    val hp = if (temple.hp > 0) temple.hp.coerceAtMost(maxHp) else maxHp

    world.createEntity { id ->
      add(id, Position.fromVec3(temple.at))
      add(id, EntityVisual(VisualKind.STRUCTURE, StaticEntityKind.TEMPLE.ordinal.toLong()))
      add(id, Health(current = hp, max = maxHp))
      add(id, CombatStats(CombatValues.ofStructure(defenseOf(temple))))
      add(id, FactionOwned(temple.faction))
      add(id, StandingTemple(temple.siteStructureId).also { it.lastHp = hp })
    }
    npcs.raise(world, temple)
    guards.raise(world, temple)
  }

  fun templeEntityOf(world: World, siteStructureId: Long): EntityId? {
    var found: EntityId? = null
    world.each(StandingTemple::class) { id, temple -> if (temple.siteStructureId == siteStructureId) found = id }

    return found
  }

  fun maxHpOf(temple: Temple): Int {
    val base = if (temple.citadel) config.temples.citadelHp else config.temples.hp
    return base + config.temples.hpPerLevel * temple.defense.level
  }

  /** The citadel rose or fell: its Order's rank-4 skills come or go with it, see `FactionSkillGrant`. */
  fun skillListsOfOrder(world: World, citadel: Temple) {
    world.query(FactionMembership::class).each { member ->
      if (get<FactionMembership>().faction == citadel.faction) {
        skillLists.push(world, member)
      }
    }
  }

  fun defenseOf(temple: Temple): Int {
    return config.temples.defense + config.temples.defensePerLevel * temple.defense.level
  }

  private fun removeStructure(structureId: Long) {
    val structure = structures.of(structureId) ?: return
    val chunkSize = worldService.config.chunkSize.toLong()
    structures.remove(structure.id, Math.floorDiv(structure.position.x, chunkSize).toInt(), Math.floorDiv(structure.position.y, chunkSize).toInt())
  }

  private fun crumble(world: World, temple: Temple, siteId: EntityId?) {
    siteId?.let(world::destroy)
    removeStructure(temple.siteStructureId)
    temple.questId?.let { questId -> jobs.submit(JOB_KEY) { quests.end(questId, QuestStatus.WITHDRAWN) } }
    temples.remove(temple)
    LOG.info { "The temple site of ${temple.faction} at ${temple.at} crumbled away" }
  }

  /** As far as a builder may stand, so a refused delivery and a refused build read alike. */
  private fun isInReach(world: World, memberId: EntityId, siteId: EntityId): Boolean {
    val memberAt = world.get(memberId, Position::class)?.toVec3L() ?: return false
    val siteAt = world.get(siteId, Position::class)?.toVec3L() ?: return false

    return memberAt.distance(siteAt) <= PlayerStructureService.RANGE_TILES
  }

  private fun looseOf(world: World, memberId: EntityId, itemIds: Set<Long>): Map<Long, Int> {
    val held = world.get(memberId, Inventory::class)?.getItems().orEmpty()

    return held.filter { it.itemId in itemIds && it.isStackable }
      .groupBy { it.itemId }
      .mapValues { (_, piles) -> piles.sumOf { it.amount } }
      .filterValues { it > 0 }
  }

  private fun siteEntityOf(world: World, structureId: Long): EntityId? {
    var found: EntityId? = null
    world.each(ConstructionSite::class) { id, site -> if (site.structureId == structureId) found = id }

    return found
  }

  companion object {
    /** What a temple and its people carry once it stands. A system that raises one declares these. */
    val RAISES: ComponentClassSet = setOf(
      Position::class, EntityVisual::class, Health::class, CombatStats::class, FactionOwned::class,
      StandingTemple::class, TempleNpc::class, TempleGuard::class, OrderNpc::class, ScriptComponent::class,
    )

    private val LOG = KotlinLogging.logger { }
    private const val JOB_KEY = "temples"
    private const val ORDER_SLOT = "order"
    private const val RUMOUR_STRENGTH = 0.8
  }
}
