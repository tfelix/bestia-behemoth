package net.bestia.zone.item.container

import net.bestia.zone.gamelog.GameEvent
import net.bestia.zone.gamelog.GameEventKind
import net.bestia.zone.gamelog.GameLog
import net.bestia.zone.item.ItemProvenance
import net.bestia.zone.item.persistence.ItemContainer
import net.bestia.zone.persistence.afterCommit
import org.springframework.context.ApplicationEventPublisher

/** Logs and announces what one change of the inventory moved to or away from masters, in the transaction of the change. */
class ItemMovements(private val gameLog: GameLog, private val events: ApplicationEventPublisher) {

  /** One pile, or one copy when [instanceId] is set. */
  data class Goods(val itemId: Long, val amount: Int, val instanceId: Long? = null, val provenance: ItemProvenance? = null) {
    companion object {
      fun of(item: ItemContainer.DetachedItem): Goods {
        return Goods(item.template.id, item.amount, item.instance?.id, item.instance?.provenance ?: item.provenance)
      }

      fun of(item: ReservedItem): Goods {
        return Goods(item.itemId, item.amount, item.uniqueId.takeIf { it != 0L }, item.provenance)
      }
    }
  }

  fun gained(masterId: Long, goods: List<Goods>, from: Long? = null, note: String? = null) {
    log(masterId, goods, sign = 1, other = from, note = note)
    announce(masterId, goods)

    val crafters = goods.mapNotNull { it.provenance?.crafterName }.distinct()
    if (crafters.isEmpty()) return

    afterCommit {
      crafters.forEach { gameLog.record(GameEvent(GameEventKind.WORK_HELD, masterId, detail = it)) }
    }
  }

  fun lost(masterId: Long, goods: List<Goods>, to: Long? = null, note: String? = null) {
    log(masterId, goods, sign = -1, other = to, note = note)
    announce(masterId, goods)
  }

  /** From one bag of the master to another: nothing gained or lost, so nothing to log. */
  fun movedBetweenBags(masterId: Long, goods: Goods) {
    announce(masterId, listOf(goods))
  }

  private fun announce(masterId: Long, goods: List<Goods>) {
    val copies = goods.filter { it.instanceId != null }.map { it.itemId }.toSet()
    if (copies.isNotEmpty()) events.publishEvent(ItemCopiesMovedEvent(this, masterId, copies))
  }

  private fun log(masterId: Long, goods: List<Goods>, sign: Int, other: Long?, note: String?) {
    if (goods.isEmpty() || gameLog === GameLog.SILENT) return

    val mover = Mover.current()
    gameLog.recordWithin(goods.map {
      GameEvent(
        kind = GameEventKind.ITEM,
        masterId = masterId,
        otherMasterId = other,
        itemId = it.itemId,
        itemInstanceId = it.instanceId,
        amount = sign.toLong() * it.amount,
        cause = mover.slice,
        detail = listOfNotNull(mover.function, note).joinToString(" "),
      )
    })
  }
}
