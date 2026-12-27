package io.github.dagas19.glasses.hub.weather

import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import kotlin.math.roundToInt

/**
 * The temperature in one city, from https://open-meteo.com/en/docs. It gets to know the city and nothing about the user.
 * [zone] = the time zone of this computer. It only picks the right one of several cities with the same name.
 */
class OpenMeteo(
    private val client: OkHttpClient,
    private val city: String,
    private val zone: String,
    private val cities: HttpUrl = "https://geocoding-api.open-meteo.com/v1/search".toHttpUrl(),
    private val forecast: HttpUrl = "https://api.open-meteo.com/v1/forecast".toHttpUrl(),
) {
    @Serializable
    private class Cities(val results: List<City> = emptyList())

    @Serializable
    private class City(val latitude: Double, val longitude: Double, val timezone: String? = null)

    @Serializable
    private class Forecast(val current: Current)

    @Serializable
    private class Current(@SerialName("temperature_2m") val temperature: Double)

    private var found: City? = null

    /** Whole degrees Celsius. Waits for the answer. Null when there is none. */
    fun temperature(): Int? = try {
        val place = found ?: find()?.also { found = it }
        place?.let {
            val url = forecast.newBuilder()
                .addQueryParameter("latitude", "${it.latitude}")
                .addQueryParameter("longitude", "${it.longitude}")
                .addQueryParameter("current", "temperature_2m")
                .build()
            get(url, Forecast.serializer()).current.temperature.roundToInt()
        }
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        // It was not the answer we know.
        null
    }

    private fun find(): City? {
        val url = cities.newBuilder().addQueryParameter("name", city).addQueryParameter("count", "10").build()
        val all = get(url, Cities.serializer()).results
        return all.find { it.timezone == zone } ?: all.firstOrNull()
    }

    private fun <T> get(url: HttpUrl, kind: DeserializationStrategy<T>): T {
        val request = Request.Builder().url(url).header("User-Agent", "nova-glasses").build()
        client.newCall(request).execute().use {
            if (!it.isSuccessful) throw IOException("answer ${it.code}")
            return json.decodeFromString(kind, it.body.string())
        }
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
