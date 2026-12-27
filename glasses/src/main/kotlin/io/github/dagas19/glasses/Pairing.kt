package io.github.dagas19.glasses

/** The hub these glasses belong to. The values come from `pairing.properties` when the app is built. */
class Pairing(
    val addresses: List<String>,
    val port: Int,
    val hubKeySha256: String,
    val id: String,
    val key: String,
)

/** Null when the app was built without the file. */
fun builtInPairing(): Pairing? = pairingOf(
    BuildConfig.PAIRING_ADDRESSES,
    BuildConfig.PAIRING_PORT,
    BuildConfig.PAIRING_HUB_KEY_SHA256,
    BuildConfig.PAIRING_ID,
    BuildConfig.PAIRING_KEY,
)

fun pairingOf(addresses: String, port: String, hubKeySha256: String, id: String, key: String): Pairing? {
    if (key.isEmpty()) return null
    return Pairing(
        addresses.split(",").map(String::trim).filter(String::isNotEmpty), port.trim().toInt(), hubKeySha256, id, key,
    )
}
