package uk.consto.buswhen.data.api

import kotlinx.serialization.json.Json

/** Tolerant JSON configuration: the public feeds contain occasional unknown/null fields. */
val appJson =
    Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }
