package com.sean.cryptoalerts.coin

/** Where the list of coins comes from. */
interface CoinSource {

    /** The coins with the biggest market value, biggest first. */
    fun fetchTop(limit: Int): List<Coin>
}
