package net.bestia.zone.item.persistence

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface ContainerSlotRepository : JpaRepository<ContainerSlot, Long> {

  @Query("SELECT DISTINCT s.reservedByTradeId FROM ContainerSlot s WHERE s.reservedByTradeId IS NOT NULL")
  fun findReservingTradeIds(): List<Long>

  /**
   * A bulk update rather than a load-and-save because there is nothing to cascade: the marker is a column on the
   * slot, and no child row hangs off it.
   *
   * @return how many slots were freed
   */
  @Modifying
  @Query("UPDATE ContainerSlot s SET s.reservedByTradeId = null WHERE s.reservedByTradeId IN :tradeIds")
  fun clearTradeReservations(@Param("tradeIds") tradeIds: Collection<Long>): Int

  /** Every slot but the gear worn in a bag of one of [wearers]. For the carry-over into a new world. */
  @Modifying
  @Query(
    "DELETE FROM ContainerSlot s WHERE s.equippedIn IS NULL " +
      "OR s.container.id IN (SELECT c.id FROM ItemContainer c WHERE c.type NOT IN :wearers)"
  )
  fun deleteAllButWornBy(@Param("wearers") wearers: Collection<ItemContainer.Type>): Int

  /** The slots holding any of [instanceIds], in every container. Clears the persistence context it bypasses. */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query("DELETE FROM ContainerSlot s WHERE s.itemInstance.id IN :instanceIds")
  fun deleteAllHolding(@Param("instanceIds") instanceIds: Collection<Long>): Int
}
