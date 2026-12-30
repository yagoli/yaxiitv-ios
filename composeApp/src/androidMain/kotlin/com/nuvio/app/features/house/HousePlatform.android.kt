package com.nuvio.app.features.house

import java.util.TimeZone
import java.util.zip.GZIPInputStream

/** This project only ships the iPhone app; the TV one has its own. */
internal actual fun readBundledAddons(): String = ""

internal actual fun utcOffsetMs(epochMs: Long): Long = TimeZone.getDefault().getOffset(epochMs).toLong()

internal actual fun gunzip(data: ByteArray, onPart: (ByteArray, Int) -> Unit) {
    val part = ByteArray(128 * 1024)
    GZIPInputStream(data.inputStream()).use { input ->
        while (true) {
            val size = input.read(part)
            if (size < 0) break
            if (size > 0) onPart(part, size)
        }
    }
}

internal actual object HouseStorage {
    private val values = mutableMapOf<String, String>()

    actual fun load(key: String): String? = values[key]

    actual fun save(key: String, value: String) {
        values[key] = value
    }
}
