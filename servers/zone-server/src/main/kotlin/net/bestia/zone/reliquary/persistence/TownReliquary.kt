package net.bestia.zone.reliquary.persistence

import jakarta.persistence.CascadeType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.OneToOne
import jakarta.persistence.Table
import net.bestia.zone.item.container.ContainerOwner
import net.bestia.zone.item.persistence.ItemContainer
import org.springframework.data.domain.Persistable

/** The treasury box in a town's temple, which holds the artifacts the town keeps. Wiped with the world. */
@Entity
@Table(name = "town_reliquary")
class TownReliquary(
  @Id
  @Column(name = "settlement", nullable = false)
  val settlement: Int = 0,

  @OneToOne(cascade = [CascadeType.ALL], orphanRemoval = true, optional = false)
  @JoinColumn(name = "container_id", nullable = false)
  override val container: ItemContainer = ItemContainer(ItemContainer.Type.NPC),
) : ContainerOwner, Persistable<Int> {

  override fun getId(): Int {
    return settlement
  }

  /** Every save merges: Spring takes an id of 0, the first town's index, for a row that was never saved. */
  override fun isNew(): Boolean {
    return false
  }
}
