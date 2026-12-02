package net.bestia.zone.blackboard.transport

import net.bestia.zone.ai.domain.bestia.CommissionHandover
import net.bestia.zone.ai.domain.bestia.HandoverBoard
import net.bestia.zone.blackboard.BlackboardInteraction
import net.bestia.zone.blackboard.BoardTowns
import net.bestia.zone.blackboard.ecs.Blackboard
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.place.ecs.Place
import net.bestia.zone.script.ScriptArgKeys
import net.bestia.zone.script.ScriptArgs
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * A bestia that carries a Transport crate into the town it is for walks to that town's board and delivers it, through
 * the board's own interaction, as its master's click would. On the tick.
 */
@Component
class BestiaCrateHandover(
  private val transports: OpenTransports,
  private val itemTemplates: ItemTemplateRegistry,
  private val towns: BoardTowns,
  private val boards: BlackboardInteraction,
) : CommissionHandover {

  override val reads: ComponentClassSet = setOf(
    OwnedBestia::class, Inventory::class, Position::class, Blackboard::class, Account::class, Master::class, Place::class,
  )

  override fun boardFor(world: World, bestiaId: EntityId): HandoverBoard? {
    val crateItemId = itemTemplates.idOf(TransportCommissions.CRATE) ?: return null
    val destinations = world.get(bestiaId, Inventory::class)?.getItems().orEmpty()
      .filter { it.itemId == crateItemId }
      .mapNotNullTo(HashSet()) { transports.destinationOf(it.uniqueId) }
    if (destinations.isEmpty()) return null

    val at = world.get(bestiaId, Position::class)?.toVec3L() ?: return null
    val town = towns.settlementAt(at)?.takeIf { it in destinations } ?: return null

    var nearest: HandoverBoard? = null
    world.query(Blackboard::class, Position::class).each { id ->
      val boardAt = get<Position>().toVec3L()
      if (towns.settlementAt(boardAt) != town) return@each
      if (nearest == null || boardAt.distance(at) < nearest!!.position.distance(at)) nearest = HandoverBoard(id, boardAt)
    }

    return nearest
  }

  override fun handOver(world: World, bestiaId: EntityId, board: HandoverBoard) {
    boards.interact(world, bestiaId, board.boardEntityId, ScriptArgs.of(ScriptArgKeys.ACTION to "deliver"))
  }
}
