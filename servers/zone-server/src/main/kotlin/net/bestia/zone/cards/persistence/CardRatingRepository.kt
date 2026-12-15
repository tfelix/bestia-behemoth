package net.bestia.zone.cards.persistence

import org.springframework.data.jpa.repository.JpaRepository

interface CardRatingRepository : JpaRepository<CardRating, Long>
