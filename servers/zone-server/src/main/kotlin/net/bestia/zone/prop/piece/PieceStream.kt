package net.bestia.zone.prop.piece

import net.bestia.worldgen.core.ChunkPos
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.message.ChunkFanOut
import net.bestia.zone.prop.PlayerStructureDestroyedEvent
import net.bestia.zone.structure.StructurePieceCatalogue
import net.bestia.zone.structure.StructureRasterizer
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.PropKindRegistry
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.prop.piece.net.ChunkStructuresSMSG
import net.bestia.zone.prop.piece.net.StructureDeltaSMSG
import net.bestia.zone.prop.piece.net.StructurePieceEntry
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.stream.ChunkSubscriptionService
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Service

/**
 * Tells clients about building pieces as chunk data: a whole column after its terrain, then per-tick deltas to
 * everyone holding the column. Pieces are never entities on the client, so this is the only way they arrive.
 *
 * Tick thread only. [flush] sends what the tick collected.
 */
@Service
class PieceStream(
  private val structures: PlayerStructureRegistry,
  private val catalogue: StructurePieceCatalogue,
  private val propKinds: PropKindRegistry,
  private val subscriptions: ChunkSubscriptionService,
  private val fanOut: ChunkFanOut,
  private val worldService: WorldService,
  /** The town buildings, which go to a client as prefabs it builds itself. Absent in tests about pieces alone. */
  private val prefabCells: PrefabCells? = null,
) {

  private class Delta {
    val added = LinkedHashMap<Long, StructurePieceEntry>()
    val removed = LinkedHashSet<Long>()
    val damaged = LinkedHashMap<Long, StructureDeltaSMSG.Damage>()
  }

  /** Packed column -> accounts that were sent its terrain and still need its pieces. */
  private val awaitingColumn = HashMap<Long, MutableSet<Long>>()

  private val deltas = HashMap<Long, Delta>()

  private val chunkSize: Long
    get() {
      return worldService.config.chunkSize.toLong()
    }

  init {
    subscriptions.onChunkSent { accountId, chunk ->
      awaitingColumn.getOrPut(pack(chunk.x, chunk.y)) { HashSet() }.add(accountId)
    }
    // A building came down or went back up: whoever holds its columns is sent them again.
    prefabCells?.onChanged { chunks ->
      for (chunk in chunks) {
        val holders = subscriptions.subscribersOfColumn(chunk.x, chunk.y)
        if (holders.isNotEmpty()) awaitingColumn.getOrPut(pack(chunk.x, chunk.y)) { HashSet() }.addAll(holders)
      }
    }
  }

  fun added(entry: StructureEntry) {
    deltaOf(entry.position).let {
      it.removed.remove(entry.id)
      it.added[entry.id] = entryOf(entry)
    }
  }

  fun removed(pieceId: Long, position: Vec3L) {
    deltaOf(position).let {
      it.added.remove(pieceId)
      it.damaged.remove(pieceId)
      it.removed.add(pieceId)
    }
  }

  /** [dealt] adds up over a tick, so several hits on one piece float one number. */
  fun damaged(entry: StructureEntry, dealt: Int) {
    val delta = deltaOf(entry.position)
    val earlier = delta.damaged[entry.id]?.dealt ?: 0
    delta.damaged[entry.id] = StructureDeltaSMSG.Damage(entry.id, missingPermilleOf(entry), earlier + dealt)
  }

  @EventListener
  fun onDestroyed(event: PlayerStructureDestroyedEvent) {
    if (catalogue.isPiece(event.kind)) removed(event.structureId, event.position)
  }

  /** Whole columns first, so a delta that follows in the same tick lands on pieces the client already has. */
  fun flush() {
    for ((column, accounts) in awaitingColumn) {
      val chunkX = unpackX(column)
      val chunkY = unpackY(column)
      val prefabs = prefabCells?.prefabsOwnedBy(chunkX, chunkY).orEmpty()
      fanOut.fanOut(accounts, ChunkStructuresSMSG(ChunkPos(chunkX, chunkY, 0), piecesIn(chunkX, chunkY), prefabs))
    }
    awaitingColumn.clear()

    for ((column, delta) in deltas) {
      val chunkX = unpackX(column)
      val chunkY = unpackY(column)
      val holders = subscriptions.subscribersOfColumn(chunkX, chunkY)
      if (holders.isEmpty()) continue

      fanOut.fanOut(
        holders,
        StructureDeltaSMSG(
          ChunkPos(chunkX, chunkY, 0),
          delta.added.values.toList(),
          delta.removed.toList(),
          delta.damaged.values.toList()
        )
      )
    }
    deltas.clear()
  }

  fun piecesIn(chunkX: Int, chunkY: Int): List<StructurePieceEntry> {
    return structures.`in`(chunkX, chunkY)
      .filter { catalogue.isPiece(it.kind) && !it.isUnderConstruction }
      .map(::entryOf)
  }

  private fun entryOf(entry: StructureEntry): StructurePieceEntry {
    return StructurePieceEntry(
      pieceId = entry.id,
      kind = entry.kind,
      localX = Math.floorMod(entry.position.x, chunkSize).toInt(),
      localY = Math.floorMod(entry.position.y, chunkSize).toInt(),
      z = entry.position.z.toInt(),
      turns = StructureRasterizer.quarterTurnsOf(entry.yaw),
      ownerMasterId = entry.ownerMasterId,
      missingPermille = missingPermilleOf(entry)
    )
  }

  private fun missingPermilleOf(entry: StructureEntry): Int {
    val maxHp = propKinds.of(entry.kind).maxHp

    return (entry.missingHp * PERMILLE / maxHp).coerceIn(0, PERMILLE)
  }

  private fun deltaOf(position: Vec3L): Delta {
    val column = pack(Math.floorDiv(position.x, chunkSize).toInt(), Math.floorDiv(position.y, chunkSize).toInt())

    return deltas.getOrPut(column) { Delta() }
  }

  private companion object {
    const val PERMILLE = 1000

    fun pack(x: Int, y: Int): Long {
      return (x.toLong() shl 32) or (y.toLong() and 0xFFFFFFFFL)
    }

    fun unpackX(packed: Long): Int {
      return (packed shr 32).toInt()
    }

    fun unpackY(packed: Long): Int {
      return packed.toInt()
    }
  }
}
