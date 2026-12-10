package net.bestia.zone.cards.persistence

import org.springframework.data.jpa.repository.JpaRepository

interface CardDealerStockRepository : JpaRepository<CardDealerStock, CardDealerStock.Key>
