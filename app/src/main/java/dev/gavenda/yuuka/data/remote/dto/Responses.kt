package dev.gavenda.yuuka.data.remote.dto

import kotlinx.serialization.Serializable

/** One unit of the source currency in the destination's, and the day it was published for. */
@Serializable
data class ExchangeRate(val rate: Double, val date: String, val source: String)
