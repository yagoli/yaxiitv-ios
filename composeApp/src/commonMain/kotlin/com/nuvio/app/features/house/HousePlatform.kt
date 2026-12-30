package com.nuvio.app.features.house

/** Add-on links placed inside the app after it is built; they are never in the source code. */
internal expect fun readBundledAddons(): String

/** Milliseconds this device's clock is ahead of UTC at [epochMs]. */
internal expect fun utcOffsetMs(epochMs: Long): Long

/** Unpacks gzip data piece by piece, so the whole guide never sits in memory. */
internal expect fun gunzip(data: ByteArray, onPart: (ByteArray, Int) -> Unit)

/** Small values kept on this device. */
internal expect object HouseStorage {
    fun load(key: String): String?
    fun save(key: String, value: String)
}
