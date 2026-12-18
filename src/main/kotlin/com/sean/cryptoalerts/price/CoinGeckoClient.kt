package com.sean.cryptoalerts.price

import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.web.client.RestClient
import java.net.http.HttpClient
import java.time.Duration

/**
 * The HTTP client used for every CoinGecko call. Timeouts matter: without them a slow API
 * would hang whatever is waiting on it forever.
 */
fun coinGeckoClient(baseUrl: String): RestClient = RestClient.builder()
    .baseUrl(baseUrl)
    .requestFactory(
        JdkClientHttpRequestFactory(
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build(),
        ).apply { setReadTimeout(Duration.ofSeconds(5)) },
    )
    .build()
