package net.bestia.zone.economy.census

import jakarta.persistence.EntityManager
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

/**
 * Every coin players hold in the database: as items in any container, and as the numbers some services keep
 * instead of items while they hold coin on a player's behalf.
 */
@Repository
class PlayerCoinQueries(private val entityManager: EntityManager) {

  @Transactional(readOnly = true)
  fun coinsHeld(coinItemId: Long): Long {
    val asItems = sum("select coalesce(sum(s.amount), 0) from ContainerSlot s where s.item.id = :coin", coinItemId)
    val bids = sum("select coalesce(sum(l.currentBid), 0) from AuctionListing l where l.bidderMasterId is not null")
    val tills = sum("select coalesce(sum(h.till), 0) from PlayerAuctionHouse h")
    val rewards = sum("select coalesce(sum(p.payLeft), 0) from BlackboardPosting p where p.settled = false")
    val collateral = sum(
      "select coalesce(sum(p.collateral), 0) from BlackboardPosting p " +
        "where p.settled = false and p.accepterMasterId is not null"
    )

    return asItems + bids + tills + rewards + collateral
  }

  private fun sum(jpql: String, coinItemId: Long? = null): Long {
    val query = entityManager.createQuery(jpql, Number::class.java)
    coinItemId?.let { query.setParameter("coin", it) }

    return query.singleResult.toLong()
  }
}
