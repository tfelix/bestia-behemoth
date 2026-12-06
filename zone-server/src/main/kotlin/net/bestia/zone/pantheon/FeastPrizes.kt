package net.bestia.zone.pantheon

import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.postal.parcel.ParcelService
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate

/**
 * Posts a feast contest's prize, the theme's soulbound laurel, to a winner's home office. By post, so a winner who is
 * away when the feast ends gets it too, and uses it when they like.
 */
@Service
class FeastPrizes(
  private val items: ItemTemplateRegistry,
  private val parcels: ParcelService,
  private val inventory: InventoryService,
  private val transactions: TransactionTemplate,
  private val jobs: AsyncJobExecutor,
) {

  fun send(masterId: Long, theme: BlessingTheme, templeName: String) {
    val laurel = items.idOf(theme.laurel) ?: return
    jobs.submit(key = masterId) {
      transactions.execute {
        parcels.postInstant(masterId, templeName) { inventory.grantInto(it, laurel, 1) }
      }
    }
  }
}
