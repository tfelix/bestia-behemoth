package net.bestia.zone.questgen.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.time.Instant

/** A master of the heir guild opened the chest of the house [dynasty]. Each opens it once. */
@Entity
@Table(name = "heir_chest_opening", uniqueConstraints = [UniqueConstraint(columnNames = ["dynasty", "master_id"])])
class HeirChestOpening(
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  var id: Long = 0,

  @Column(nullable = false)
  var dynasty: Int = 0,

  @Column(name = "master_id", nullable = false)
  var masterId: Long = 0,

  @Column(name = "opened_at", nullable = false)
  var openedAt: Instant = Instant.EPOCH,
)
