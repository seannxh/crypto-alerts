package com.sean.cryptoalerts.alert

import java.math.BigDecimal
import java.time.Instant

enum class Direction { ABOVE, BELOW }

enum class AlertStatus { ACTIVE, TRIGGERED }

/**
 * A rule like "tell me when bitcoin goes above 100000".
 *
 * The coin is the CoinGecko id (for example "bitcoin" or "ethereum").
 * Prices use BigDecimal because floating-point numbers are wrong for money.
 */
data class AlertRule(
    val id: String,
    val userId: String,
    val coin: String,
    val direction: Direction,
    val targetPrice: BigDecimal,
    val status: AlertStatus,
    val createdAt: Instant,
    val triggeredAt: Instant? = null,
    val triggeredPrice: BigDecimal? = null,
) {
    /** True when this price is at or past the target in the rule's direction. */
    fun isCrossedBy(price: BigDecimal): Boolean = when (direction) {
        Direction.ABOVE -> price >= targetPrice
        Direction.BELOW -> price <= targetPrice
    }
}
