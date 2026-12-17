package com.sean.cryptoalerts.alert

import jakarta.validation.Valid
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Pattern
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.math.BigDecimal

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
    val targetPrice: BigDecimal?,
)

@RestController
@RequestMapping("/api/alerts")
class AlertController(private val service: AlertService) {

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun create(@Valid @RequestBody request: CreateAlertRequest): AlertRule =
        // Validation has already rejected nulls, so the !! calls are safe.
        service.create(request.coin!!, request.direction!!, request.targetPrice!!)

    @GetMapping
    fun list(): List<AlertRule> = service.list()

    @DeleteMapping("/{id}")
    fun delete(@PathVariable id: String): ResponseEntity<Void> =
        if (service.delete(id)) {
            ResponseEntity.noContent().build()
        } else {
            ResponseEntity.notFound().build()
        }
}
