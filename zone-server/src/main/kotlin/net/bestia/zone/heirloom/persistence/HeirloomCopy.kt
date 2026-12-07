package net.bestia.zone.heirloom.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/**
 * One master's copy of a family's heirloom. Keyed by the copy, like a relic, so it goes with the copy. It keeps
 * what the copy's name is drawn from, so naming it never has to work out the families of the world.
 */
@Entity
@Table(name = "heirloom_copy")
class HeirloomCopy(
  @Id
  @Column(name = "item_instance_id", nullable = false)
  var itemInstanceId: Long = 0,

  @Column(nullable = false)
  var site: Int = 0,

  @Column(name = "remains_order", nullable = false)
  var order: Int = 0,

  @Column(nullable = false)
  var settlement: Int = 0,

  @Column(name = "ancestor_seed", nullable = false)
  var ancestorSeed: Long = 0,

  var house: Int? = null,

  @Column(name = "master_id", nullable = false)
  var masterId: Long = 0,
)
