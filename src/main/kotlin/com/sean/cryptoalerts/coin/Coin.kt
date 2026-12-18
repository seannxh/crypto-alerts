package com.sean.cryptoalerts.coin

/** A coin a person can pick for an alert. [id] is what alerts and prices use, like "bitcoin". */
data class Coin(val id: String, val symbol: String, val name: String)
