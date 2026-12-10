package net.bestia.zone.cards.persistence

import jakarta.persistence.CascadeType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.OneToOne
import jakarta.persistence.Table
import net.bestia.zone.item.persistence.ItemContainer

/**
 * The cards one album holds. Keyed by the album's item instance, like an item bundle, so an album that is traded,
 * mailed or dropped keeps its cards with no code in those paths knowing about albums. The cards sit in their own
 * container, so the album weighs the same full or empty.
 */
@Entity
@Table(name = "card_album")
class CardAlbum(
  @Id
  @Column(name = "item_instance_id", nullable = false)
  val itemInstanceId: Long = 0,
) {

  @OneToOne(cascade = [CascadeType.ALL], orphanRemoval = true, optional = false)
  @JoinColumn(name = "container_id", nullable = false)
  val container: ItemContainer = ItemContainer(ItemContainer.Type.ALBUM)
}
