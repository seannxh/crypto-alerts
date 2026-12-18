package com.sean.cryptoalerts.alert

import jakarta.validation.Valid
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Digits
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Pattern
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.math.BigDecimal
import java.security.Principal

/**
 * The fields are nullable so a missing field is reported by validation
 * as a clean 400 error instead of a JSON parsing failure.
 */
data class CreateAlertRequest(
    @field:NotNull(message = "coin is required")
    @field:Pattern(regexp = "^[A-Za-z0-9-]{1,50}$", message = "coin must be letters, digits or dashes")
    val coin: String?,

    @field:NotNull(message = "direction is required (ABOVE or BELOW)")
    val direction: Direction?,

    @field:NotNull(message = "targetPrice is required")
    @field:DecimalMin(value = "0", inclusive = false, message = "targetPrice must be greater than 0")
    // The database column holds 20 digits before the point and 18 after it.
    @field:Digits(integer = 20, fraction = 18, message = "targetPrice has too many digits")
    val targetPrice: BigDecimal?,
)

/**
 * Every endpoint needs a logged-in user. The Principal is that user: its name is the
 * user id stored in their session, so a user can only ever reach their own alerts.
 */
@RestController
@RequestMapping("/api/alerts")
class AlertController(
    private val service: AlertService,
    private val creation: AlertCreationService,
) {

    /**
     * Send an Idempotency-Key header to make retries safe. A retry with the same key
     * returns the original alert, marked with an Idempotent-Replayed header.
     */
    @PostMapping
    fun create(
        user: Principal,
        @RequestHeader("Idempotency-Key", required = false) idempotencyKey: String?,
        @Valid @RequestBody request: CreateAlertRequest,
    ): ResponseEntity<AlertRule> {
        // Validation has already rejected nulls, so the !! calls are safe.
        val result = creation.create(
            user.name, idempotencyKey, request.coin!!, request.direction!!, request.targetPrice!!,
        )

        val response = ResponseEntity.status(HttpStatus.CREATED)
        if (result.replayed) response.header("Idempotent-Replayed", "true")
        return response.body(result.rule)
    }

    @GetMapping
    fun list(user: Principal): List<AlertRule> = service.list(user.name)

    @DeleteMapping("/{id}")
    fun delete(user: Principal, @PathVariable id: String): ResponseEntity<Void> =
        // Someone else's alert gets the same 404 as one that doesn't exist.
        if (service.delete(user.name, id)) {
            ResponseEntity.noContent().build()
        } else {
            ResponseEntity.notFound().build()
        }
}
