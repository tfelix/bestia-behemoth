package net.bestia.zone.prop.piece

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.prop.PlayerStructureDestroyedEvent
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.PropKindRegistry
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.prop.StructureSalvage
import net.bestia.zone.structure.StructureCollision
import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service

/**
 * Damage to building pieces that are not entities, written straight to their rows. Hits are queued during the tick and
 * applied once by `PieceDamageSystem`, so a piece struck by three areas loses its health in one write and one delta.
 *
 * Tick thread only.
 */
@Service
class PieceDamage(
  private val structures: PlayerStructureRegistry,
  private val propKinds: PropKindRegistry,
  private val collision: StructureCollision,
  private val stream: PieceStream,
  private val salvage: StructureSalvage,
  private val events: ApplicationEventPublisher,
  private val worldService: WorldService,
) {

  private class Hits(var amount: Int, var lastSourceId: EntityId, var lastSourceAccount: AccountId?)

  private val queued = LinkedHashMap<Long, Hits>()

  val reads: ComponentClassSet
    get() {
      return salvage.reads
    }

  val writes: ComponentClassSet
    get() {
      return salvage.writes
    }

  fun queue(pieceId: Long, amount: Int, sourceId: EntityId, sourceAccount: AccountId?) {
    val hits = queued.getOrPut(pieceId) { Hits(0, sourceId, sourceAccount) }
    hits.amount += amount
    hits.lastSourceId = sourceId
    hits.lastSourceAccount = sourceAccount
  }

  fun apply(world: World) {
    if (queued.isEmpty()) return

    for ((pieceId, hits) in queued) {
      val entry = structures.of(pieceId) ?: continue
      // Promoted since it was struck: its health is the entity's now, and the ordinary path owns it.
      if (world.isAlive(pieceId)) continue

      val missingHp = entry.missingHp + hits.amount
      if (missingHp >= propKinds.of(entry.kind).maxHp) {
        destroy(world, entry, hits)
      } else {
        structures.setWear(pieceId, missingHp, entry.repairStockHp)
        structures.of(pieceId)?.let { stream.damaged(it, hits.amount) }
      }
    }
    queued.clear()
  }

  private fun destroy(world: World, entry: StructureEntry, hits: Hits) {
    val salvager = hits.lastSourceAccount
    if (salvager != null && salvager != entry.ownerAccountId && world.isAlive(hits.lastSourceId)) {
      salvage.salvage(world, entry, entry.position, hits.lastSourceId, salvager)
    }

    val chunkSize = worldService.config.chunkSize.toLong()
    structures.remove(
      structureId = entry.id,
      chunkX = Math.floorDiv(entry.position.x, chunkSize).toInt(),
      chunkY = Math.floorDiv(entry.position.y, chunkSize).toInt()
    )
    collision.fall(entry.id)
    events.publishEvent(PlayerStructureDestroyedEvent(this, entry.id, entry.kind, entry.position))

    LOG.info { "Building piece ${entry.id} was knocked down at ${entry.position}" }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
