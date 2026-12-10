package net.bestia.zone.item.ecs

import net.bestia.zone.item.ItemProvenance
import net.bestia.zone.item.enchant.HeldItemEnchantment
import net.bestia.zone.item.essence.Essence
import net.bestia.zone.item.stat.StatValue
import net.bestia.bnet.proto.InventoryComponentSMSGProto
import net.bestia.bnet.proto.StateBatchSmsgProto
import net.bestia.zone.message.EntitySMSG

data class InventoryComponentSMSG(
  override val entityId: Long,
  val items: List<InventoryItem>
) : EntitySMSG {

  override fun writeTo(update: StateBatchSmsgProto.EntityUpdate.Builder) {
    val protoItems = items.map { item ->
      InventoryComponentSMSGProto.InventoryItem.newBuilder()
        .setItemId(item.itemId)
        .setUniqueId(item.uniqueId)
        .setAmount(item.amount)
        .setEquipped(item.equipped)
        .setDurability(item.durability)
        .setMaxDurability(item.maxDurability)
        .setSlots(item.slots)
        .setUpgradeLevel(item.upgradeLevel)
        .setItemLevel(item.itemLevel)
        .addAllRolledStats(item.rolledStats.map { it.toProto() })
        .setPlayerItemId(item.playerItemId)
        .setCraftedBy(item.provenance?.crafterName.orEmpty())
        .setCraftedIn(item.provenance?.worldName.orEmpty())
        .setTitle(item.title.orEmpty())
        .apply { item.weight?.let { setWeight(it) } }
        .apply { item.origin?.let { setOrigin(it.toProto()) } }
        .addAllEssences(item.essences.map { it.toProto() })
        .apply { item.heldEssence?.let { setHeldEssence(it.toProto()) } }
        .addAllEnchantments(item.enchantments.map { it.toProto() })
        .build()
    }

    val inventoryComponent = InventoryComponentSMSGProto.InventoryComponentSMSG.newBuilder()
      .addAllItems(protoItems)
      .build()

    update.addComponents(StateBatchSmsgProto.ComponentDelta.newBuilder().setInventory(inventoryComponent))
  }

  private fun CopyOrigin.toProto(): InventoryComponentSMSGProto.ItemOrigin =
    InventoryComponentSMSGProto.ItemOrigin.newBuilder()
      .setWorld(worldName)
      .setFoundBy(foundBy)
      .setFoundAt(foundAt.epochSecond)
      .build()

  data class InventoryItem(
    val itemId: Int,
    val uniqueId: Long,
    val amount: Int,
    val equipped: Boolean = false,
    val durability: Int = 0,
    val maxDurability: Int = 0,
    val slots: Int = 0,
    val upgradeLevel: Int = 0,
    val itemLevel: Int = 0,
    val rolledStats: List<StatValue> = emptyList(),
    val playerItemId: Long = uniqueId,
    val provenance: ItemProvenance? = null,
    val title: String? = null,
    val weight: Int? = null,
    val origin: CopyOrigin? = null,
    val essences: List<Essence> = emptyList(),
    val heldEssence: Essence? = null,
    val enchantments: List<HeldItemEnchantment> = emptyList()
  )
}