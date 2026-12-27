package io.github.dagas19.glasses.hub.weather

import java.nio.file.Files
import java.nio.file.Path

/** The user may write the name of a city into this file. */
fun cityFile(): Path = Path.of(System.getProperty("user.home"), ".nova-glasses", "city")

/** The city in [file], else the one in the name of the time zone, as in "Europe/Oslo". Null when there is none. */
fun homeCity(file: Path, zone: String): String? {
    val chosen = if (Files.isReadable(file)) Files.readString(file).trim().lines().first() else ""
    return chosen.ifEmpty { cityOf(zone) }
}

private fun cityOf(zone: String): String? =
    zone.substringAfterLast('/', "").replace('_', ' ').takeIf { it.isNotEmpty() && !zone.startsWith("Etc/") }
