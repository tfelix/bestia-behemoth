package net.bestia.zone.item.persistence

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Repository

@Repository
interface ItemInstanceRepository : JpaRepository<ItemInstance, Long> {

  @Modifying
  @Query("update ItemInstance i set i.durability = :durability where i.id = :id")
  fun updateDurability(@Param("id") id: Long, @Param("durability") durability: Int): Int

  /** Turns these copies into another item wherever they are held, since a bag slot reads its item off them. */
  @Modifying
  @Query("update ItemInstance i set i.item = :item where i.id in :ids")
  fun retemplate(@Param("ids") ids: Collection<Long>, @Param("item") item: Item): Int

  /** Instances that no slot holds any more. */
  @Query("SELECT i.id FROM ItemInstance i WHERE NOT EXISTS (SELECT s.id FROM ContainerSlot s WHERE s.itemInstance = i)")
  fun findIdsInNoSlot(): List<Long>

  /** Every copy of [item], wherever it is held. */
  @Query("SELECT i.id FROM ItemInstance i WHERE i.item = :item")
  fun findIdsOf(@Param("item") item: Item): List<Long>
}

fun ItemInstanceRepository.findByIdOrThrow(instanceId: Long): ItemInstance =
  findByIdOrNull(instanceId)
    ?: throw IllegalStateException("No item instance with id $instanceId")
