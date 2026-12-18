package com.sean.cryptoalerts.alert

import com.jayway.jsonpath.JsonPath
import com.sean.cryptoalerts.idempotency.FakeIdempotencyStore
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.transaction.support.TransactionOperations
import tools.jackson.databind.json.JsonMapper
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.security.Principal
import java.time.Clock
import kotlin.test.assertEquals

class AlertControllerTest {

    private val user = Principal { "user-1" }

    private val service = AlertService(InMemoryAlertRepository(), AlertNotifier { }, Clock.systemUTC())
    private val creation = AlertCreationService(
        service,
        FakeIdempotencyStore(),
        JsonMapper.builder().findAndAddModules().build(),
        TransactionOperations.withoutTransaction(),
    )
    private val mvc: MockMvc = MockMvcBuilders.standaloneSetup(AlertController(service, creation)).build()

    private fun createAlert(body: String, idempotencyKey: String? = null) =
        mvc.perform(
            post("/api/alerts")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .principal(user)
                .apply { if (idempotencyKey != null) header("Idempotency-Key", idempotencyKey) },
        )

    @Test
    fun `POST creates an alert and returns 201`() {
        createAlert("""{"coin":"Bitcoin","direction":"ABOVE","targetPrice":100000}""")
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.coin").value("bitcoin"))
            .andExpect(jsonPath("$.direction").value("ABOVE"))
            .andExpect(jsonPath("$.status").value("ACTIVE"))
    }

    @Test
    fun `POST rejects a target price of zero`() {
        createAlert("""{"coin":"bitcoin","direction":"ABOVE","targetPrice":0}""")
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `POST rejects a missing coin`() {
        createAlert("""{"direction":"ABOVE","targetPrice":100000}""")
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `POST rejects a coin with odd characters`() {
        createAlert("""{"coin":"bit coin!","direction":"ABOVE","targetPrice":100000}""")
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `retrying POST with the same Idempotency-Key returns the same alert`() {
        val body = """{"coin":"bitcoin","direction":"ABOVE","targetPrice":100000}"""

        val first = createAlert(body, idempotencyKey = "abc-123")
            .andExpect(status().isCreated)
            .andExpect(header().doesNotExist("Idempotent-Replayed"))
            .andReturn().response.contentAsString
        val retry = createAlert(body, idempotencyKey = "abc-123")
            .andExpect(status().isCreated)
            .andExpect(header().string("Idempotent-Replayed", "true"))
            .andReturn().response.contentAsString

        assertEquals(JsonPath.read<String>(first, "$.id"), JsonPath.read<String>(retry, "$.id"))
        mvc.perform(get("/api/alerts").principal(user)).andExpect(jsonPath("$.length()").value(1))
    }

    @Test
    fun `POST rejects a badly shaped Idempotency-Key`() {
        createAlert("""{"coin":"bitcoin","direction":"ABOVE","targetPrice":100000}""", idempotencyKey = "has space")
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `GET lists the created alerts`() {
        createAlert("""{"coin":"bitcoin","direction":"ABOVE","targetPrice":100000}""")
        createAlert("""{"coin":"ethereum","direction":"BELOW","targetPrice":2000}""")

        mvc.perform(get("/api/alerts").principal(user))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].coin").value("bitcoin"))
            .andExpect(jsonPath("$[1].coin").value("ethereum"))
    }

    @Test
    fun `DELETE removes an alert and returns 204`() {
        val rule = service.create("user-1", "bitcoin", Direction.ABOVE, java.math.BigDecimal("100000"))

        mvc.perform(delete("/api/alerts/${rule.id}").principal(user)).andExpect(status().isNoContent)
        mvc.perform(get("/api/alerts").principal(user)).andExpect(jsonPath("$.length()").value(0))
    }

    @Test
    fun `DELETE returns 404 for an unknown alert`() {
        mvc.perform(delete("/api/alerts/does-not-exist").principal(user)).andExpect(status().isNotFound)
    }
}
