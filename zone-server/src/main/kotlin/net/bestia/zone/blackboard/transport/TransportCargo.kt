package net.bestia.zone.blackboard.transport

import net.bestia.zone.blackboard.BoardEscrow
import net.bestia.zone.blackboard.persistence.BlackboardPosting
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.GroundItemStack
import net.bestia.zone.item.ecs.GroundStackRemoval
import net.bestia.zone.item.persistence.ItemContainer
import net.bestia.zone.item.persistence.ItemInstanceRepository
import net.bestia.zone.persistence.afterCommit
import net.bestia.zone.postal.parcel.ParcelService
import org.springframework.stereotype.Component

/**
 * The goods of a Transport commission and the crate they travel in. Every way a job ends goes through here, so no
 * crate outlives its commission and no goods are lost that nobody stole. Inside the caller's transaction.
 */
@Component
class TransportCargo(
  private val parcels: ParcelService,
  private val inventoryService: InventoryService,
  private val itemInstances: ItemInstanceRepository,
  private val masters: MasterEntityResolver,
  private val groundStackRemoval: GroundStackRemoval,
  private val world: WorldView,
) {

  /** The goods arrived: into [recipientMasterId]'s mailbox at once. */
  fun handOver(posting: BlackboardPosting, recipientMasterId: Long) {
    val goods = posting.cargo?.removeAllFree().orEmpty()
    if (goods.isEmpty()) {
      return
    }
    parcels.postInstant(recipientMasterId, BoardEscrow.SENDER_NAME) { parcel -> goods.forEach { parcel.add(it) } }
  }

  /** The job ended without a delivery: whatever goods are left go home, and the crate is gone wherever it is. */
  fun unload(posting: BlackboardPosting) {
    if (posting.cargo == null) {
      return
    }
    handOver(posting, posting.posterMasterId)
    removeCrate(posting)
  }

  /** Destroys the crate in the database, and after the commit in the accepter's bag or on the ground. */
  fun removeCrate(posting: BlackboardPosting) {
    val crateId = posting.crateInstanceId ?: return
    val accepter = posting.accepterMasterId
    if (accepter == null || !inventoryService.destroyInstance(accepter, crateId)) {
      itemInstances.findById(crateId).ifPresent { itemInstances.delete(it) }
    }
    posting.crateInstanceId = null

    afterCommit {
      val carrier = accepter?.let(masters::playedMasterEntityOf)
      world.post {
        carrier?.let { get(it, Inventory::class)?.removeByUniqueId(crateId) }
        query(GroundItemStack::class).each { id ->
          if (get<GroundItemStack>().uniqueId == crateId) groundStackRemoval.remove(this@post, id)
        }
      }
    }
  }

  private fun ItemContainer.add(item: ItemContainer.DetachedItem) {
    val instance = item.instance
    if (instance != null) addInstance(instance) else addStackable(item.template, item.amount, item.provenance)
  }
}
