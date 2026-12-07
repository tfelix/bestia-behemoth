package net.bestia.zone.pantheon.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table

/** A priest's letter a master carries for the request [questId] of [fromTown]'s temple. The item does not say whose. */
@Entity
@Table(name = "temple_letter")
class TempleLetter(
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  var id: Long = 0,

  @Column(name = "master_id", nullable = false)
  var masterId: Long = 0,

  @Column(name = "from_town", nullable = false)
  var fromTown: Int = 0,

  @Column(name = "quest_id", nullable = false)
  var questId: Long = 0,
)
