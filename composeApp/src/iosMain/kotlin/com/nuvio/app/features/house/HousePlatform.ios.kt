package com.nuvio.app.features.house

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSBundle
import platform.Foundation.NSDate
import platform.Foundation.NSString
import platform.Foundation.NSTimeZone
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDefaults
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localTimeZone
import platform.Foundation.secondsFromGMTForDate
import platform.Foundation.stringWithContentsOfFile
import platform.zlib.ZLIB_VERSION
import platform.zlib.Z_NO_FLUSH
import platform.zlib.Z_OK
import platform.zlib.Z_STREAM_END
import platform.zlib.inflate
import platform.zlib.inflateEnd
import platform.zlib.inflateInit2_
import platform.zlib.z_stream

@OptIn(ExperimentalForeignApi::class)
internal actual fun readBundledAddons(): String {
    val path = NSBundle.mainBundle.pathForResource("house_addons", "txt") ?: return ""
    return NSString.stringWithContentsOfFile(path, NSUTF8StringEncoding, null).orEmpty()
}

internal actual fun utcOffsetMs(epochMs: Long): Long =
    NSTimeZone.localTimeZone.secondsFromGMTForDate(NSDate.dateWithTimeIntervalSince1970(epochMs / 1000.0)) * 1000L

@OptIn(ExperimentalForeignApi::class)
internal actual fun gunzip(data: ByteArray, onPart: (ByteArray, Int) -> Unit) {
    if (data.isEmpty()) return
    val part = ByteArray(128 * 1024)
    memScoped {
        val stream = alloc<z_stream>()
        data.usePinned { input ->
            stream.next_in = input.addressOf(0).reinterpret()
            stream.avail_in = data.size.convert()
            // 32 more than the window size: finds out by itself whether it is gzip or zlib.
            val started = inflateInit2_(stream.ptr, 15 + 32, ZLIB_VERSION, sizeOf<z_stream>().toInt())
            check(started == Z_OK) { "zlib $started" }
            try {
                part.usePinned { output ->
                    var status = Z_OK
                    while (status == Z_OK) {
                        stream.next_out = output.addressOf(0).reinterpret()
                        stream.avail_out = part.size.convert()
                        status = inflate(stream.ptr, Z_NO_FLUSH)
                        val size = part.size - stream.avail_out.toInt()
                        if (size > 0) onPart(part, size)
                    }
                    check(status == Z_STREAM_END) { "zlib $status" }
                }
            } finally {
                inflateEnd(stream.ptr)
            }
        }
    }
}

internal actual object HouseStorage {
    actual fun load(key: String): String? = NSUserDefaults.standardUserDefaults.stringForKey("house_$key")

    actual fun save(key: String, value: String) {
        NSUserDefaults.standardUserDefaults.setObject(value, forKey = "house_$key")
    }
}
