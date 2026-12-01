package net.bestia.zone.faction.envoy

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.worldgen.core.Faction
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.observe.DeedFact
import net.bestia.zone.entity.observe.DeedObserver
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.FactionService
import net.bestia.zone.faction.novitiate.Novitiates
import net.bestia.zone.faction.novitiate.PilgrimageSite
import net.bestia.zone.faction.temple.CitadelCornerstoneKitScript
import net.bestia.zone.faction.temple.TempleCornerstoneKitScript
import net.bestia.zone.faction.temple.TemplePlacement
import net.bestia.zone.faction.temple.TempleRegistry
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ObtainItemIntent
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.place.ecs.PlaceNameService
import net.bestia.zone.quest.QuestService
import net.bestia.zone.script.EntityScript
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Speaking to an Envoy counts as talking to it for any quest, and asks to join its Order: a master who may
 * swear begins or continues the Novitiate there, whose pilgrimage leads to the Order's nearest temple. A member of the Order gets a Temple Cornerstone, if it carries none,
 * and takes the quests of its Order's temples that ask for materials.
 */
@Component
class EnvoyScript(
  private val factions: FactionService,
  private val novitiates: Novitiates,
  private val deedObservers: List<DeedObserver>,
  private val jobs: AsyncJobExecutor,
  private val temples: TempleRegistry,
  private val quests: QuestService,
  private val placement: TemplePlacement,
  private val placeNames: PlaceNameService,
  private val config: FactionConfig,
) : EntityScript {

  override fun onInteract(world: World, actorId: EntityId, entityId: EntityId): OpError? {
    val envoy = world.get(entityId, FactionEnvoy::class) ?: return null
    val master = world.get(actorId, Master::class) ?: return null
    val accountId = world.get(actorId, Account::class)?.accountId ?: return null
    if (!isInTalkingRange(world, actorId, entityId)) {
      return OpError.TALK_OUT_OF_RANGE
    }

    deedObservers.forEach { it.onDeed(world, DeedFact(actorId, DeedFact.Deed.TALKED_TO, envoy.target)) }

    val membership = world.get(actorId, FactionMembership::class) ?: FactionMembership()
    if (membership.faction == envoy.faction) {
      handCornerstones(world, actorId, envoy.faction)
      takeTempleQuests(master.masterId, envoy.faction)
      return null
    }
    when (factions.refusalToSwear(world, actorId)) {
      FactionService.Refusal.ALREADY_SWORN -> return OpError.FACTION_SWORN_ELSEWHERE
      FactionService.Refusal.STILL_UNSWORN -> return OpError.FACTION_STILL_UNSWORN
      FactionService.Refusal.LEVEL_TOO_LOW -> return OpError.FACTION_LEVEL_TOO_LOW
      null -> Unit
    }

    val visitor = Novitiates.Visitor(master.masterId, accountId, actorId)
    val temple = nearestTemple(world, entityId, envoy.faction)
    jobs.submit(master.masterId) { novitiates.visit(visitor, envoy.faction, envoy.settlementIndex, temple) }

    return null
  }

  /**
   * The Cornerstone is free; one at a time keeps a member from filling the land with them. A member of high rank also
   * gets the Citadel Cornerstone while its Order may raise its citadel.
   */
  private fun handCornerstones(world: World, memberId: EntityId, faction: Faction) {
    hand(world, memberId, TempleCornerstoneKitScript.ITEM_ID)
    val membership = world.get(memberId, FactionMembership::class) ?: return
    if (config.rankFor(membership.rankPoints) >= config.temples.citadelRank && placement.citadelRefusal(faction) == null) {
      hand(world, memberId, CitadelCornerstoneKitScript.ITEM_ID)
    }
  }

  private fun hand(world: World, memberId: EntityId, itemId: Long) {
    if (world.get(memberId, Inventory::class)?.hasItem(itemId.toInt()) == true) {
      return
    }

    val pending = world.get(memberId, ObtainItemIntent.CreateItemsIntent::class)?.grants.orEmpty()
    world.add(memberId, ObtainItemIntent.CreateItemsIntent(pending + ObtainItemIntent.CreateItemIntent(itemId, 1)))
  }

  private fun takeTempleQuests(masterId: Long, faction: Faction) {
    val questIds = temples.all().filter { it.faction == faction }.mapNotNull { it.questId }
    if (questIds.isEmpty()) {
      return
    }

    jobs.submit(masterId) {
      questIds.filter { quests.viewFor(masterId, it) == null }.forEach { quests.accept(masterId, it) }
    }
  }

  /** Found on the tick, which the temples belong to. */
  private fun nearestTemple(world: World, envoyId: EntityId, faction: Faction): PilgrimageSite? {
    val envoyAt = world.get(envoyId, Position::class)?.toVec3L() ?: return null
    val temple = temples.nearestStanding(faction, envoyAt) ?: return null

    return PilgrimageSite.temple(temple.siteStructureId, placeNames.resolve(temple.at.x, temple.at.y).name)
  }

  private fun isInTalkingRange(world: World, actorId: EntityId, envoyId: EntityId): Boolean {
    val actorAt = world.get(actorId, Position::class)?.toVec3L() ?: return false
    val envoyAt = world.get(envoyId, Position::class)?.toVec3L() ?: return false

    return actorAt.distance(envoyAt) <= TALK_RANGE
  }

  private companion object {
    /** The range at which townsfolk talk, see `TalkService`. */
    const val TALK_RANGE = 10L
  }
}
