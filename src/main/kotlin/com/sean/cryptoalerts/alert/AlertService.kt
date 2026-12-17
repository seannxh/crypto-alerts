package com.sean.cryptoalerts.alert

import org.springframework.stereotype.Service
import java.math.BigDecimal
import java.time.Clock
import java.util.UUID

@Service
class AlertService(
    private val repository: AlertRepository,
    private val clock: Clock,
) {

    fun create(coin: String, direction: Direction, targetPrice: BigDecimal): AlertRule {
        val rule = AlertRule(
            id = UUID.randomUUID().toString(),
            coin = coin.trim().lowercase(),
            direction = direction,
            targetPrice = targetPrice,
            status = AlertStatus.ACTIVE,
            createdAt = clock.instant(),
        )
        return repository.save(rule)
    }

    fun list(): List<AlertRule> = repository.findAll()

    /** Returns true if a rule was deleted, false if there was no rule with that id. */
    fun delete(id: String): Boolean = repository.deleteById(id)
}
