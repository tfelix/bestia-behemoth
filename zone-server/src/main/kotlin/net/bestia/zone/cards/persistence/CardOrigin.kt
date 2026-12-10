package net.bestia.zone.cards.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/**
 * Where a card copy was found. Keyed by the copy, so it goes with the card through trade and post. Names rather
 * than ids, so it still reads right after the finder is deleted or the world is reset.
 */
@Entity
@Table(name = "card_origin")
class CardOrigin(
  @Id
  @Column(name = "item_instance_id", nullable = false)
  var itemInstanceId: Long = 0,

  @Column(name = "world_name", nullable = false, length = 64)
  var worldName: String = "",

  @Column(name = "found_by", nullable = false, length = 64)
  var foundBy: String = "",

  @Column(name = "found_at", nullable = false)
  var foundAt: Instant = Instant.EPOCH,
)
