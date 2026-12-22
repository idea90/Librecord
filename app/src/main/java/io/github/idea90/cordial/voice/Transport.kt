package io.github.idea90.cordial.voice

/**
 * Encryption for Discord's voice UDP packets (RTP), from the native `librecord_dave` library
 * (source in `native/dave`).
 *
 * Open a cipher with the session's `secret_key`, use its [Long] handle for every packet, and
 * [free] it once. A handle never changes after [open], so the receive and send threads can share
 * it. This object doesn't load the library; callers check [Dave.available] first, which does.
 */
object Transport {
    /** `aead_aes256_gcm_rtpsize`. */
    const val MODE_AES = 0
    /** `aead_xchacha20_poly1305_rtpsize`. */
    const val MODE_XCHACHA = 1

    /** The mode number for a Discord mode name, or null for modes we don't speak. */
    fun modeOf(name: String): Int? = when (name) {
        "aead_aes256_gcm_rtpsize" -> MODE_AES
        "aead_xchacha20_poly1305_rtpsize" -> MODE_XCHACHA
        else -> null
    }

    /** Starts a cipher from a 32-byte [key]. Throws [IllegalStateException] on a bad mode or key. */
    @JvmStatic external fun open(mode: Int, key: ByteArray): Long
    @JvmStatic external fun free(handle: Long)

    /**
     * Decrypts the first [length] bytes of [packet] and returns the media payload (the RTP
     * extension is already removed). Null when the packet is damaged or not ours: that happens on
     * UDP, so just skip it.
     */
    @JvmStatic external fun decryptRtp(handle: Long, packet: ByteArray, length: Int): ByteArray?

    /** Decrypts an RTCP packet, whole: its 8 clear bytes, then the reports. Null when it's not ours. */
    @JvmStatic external fun decryptRtcp(handle: Long, packet: ByteArray, length: Int): ByteArray?

    /**
     * Builds a ready-to-send packet from its clear [header] (12 bytes for RTP, 16 with an extension,
     * 8 for RTCP), the [payload] and a counter [nonce], which must never repeat for one key.
     */
    @JvmStatic external fun encryptRtp(handle: Long, header: ByteArray, payload: ByteArray, nonce: Int): ByteArray
}
