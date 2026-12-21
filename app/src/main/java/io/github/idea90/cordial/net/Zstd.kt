package io.github.idea90.cordial.net

/**
 * zstd-stream decompression for the gateway, from the native `librecord_dave` library (Rust
 * `zstd` crate). Discord compresses everything it sends this way when asked, typically to a
 * fraction of its size, which saves a lot of mobile data.
 */
object Zstd {
    /** True when the native library loaded; otherwise the gateway runs uncompressed. */
    val available: Boolean get() = io.github.idea90.cordial.voice.Dave.available

    /** A context for one gateway connection. Free it with [free] when that connection ends. */
    @JvmStatic external fun create(): Long
    @JvmStatic external fun free(handle: Long)
    /** One WebSocket message in, one gateway message (JSON bytes) out. Throws on corrupt data. */
    @JvmStatic external fun decompress(handle: Long, data: ByteArray): ByteArray
}
