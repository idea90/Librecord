package io.github.idea90.cordial.voice

/**
 * Discord's voice and video end-to-end encryption (DAVE), from the native `librecord_dave`
 * library (Rust, the `davey` crate; source in `native/dave`).
 *
 * Every call has one session. Methods take its [Long] handle and throw [IllegalStateException]
 * when the protocol rejects something. [DaveSession] wraps this for everyday use.
 */
object Dave {
    /** False on phones the library isn't built for (it's 64-bit ARM only); calls can't work there. */
    val available: Boolean by lazy { runCatching { System.loadLibrary("librecord_dave") }.isSuccess }

    @JvmStatic external fun create(protocol: Int, userId: Long, channelId: Long): Long
    @JvmStatic external fun free(handle: Long)
    @JvmStatic external fun reinit(handle: Long, protocol: Int, userId: Long, channelId: Long)
    @JvmStatic external fun reset(handle: Long)
    @JvmStatic external fun setExternalSender(handle: Long, data: ByteArray)
    @JvmStatic external fun createKeyPackage(handle: Long): ByteArray
    /** Null when there's nothing to send back; else the commit, and the welcome when there is one. */
    @JvmStatic external fun processProposals(handle: Long, op: Int, proposals: ByteArray, expectedUserIds: LongArray?): Array<ByteArray>?
    @JvmStatic external fun processWelcome(handle: Long, welcome: ByteArray, recognizedUserIds: LongArray?)
    @JvmStatic external fun processCommit(handle: Long, commit: ByteArray): Boolean
    @JvmStatic external fun prepareTransition(handle: Long, transitionId: Int, protocol: Int)
    @JvmStatic external fun executeTransition(handle: Long, transitionId: Int): Boolean
    /** 0 inactive, 1 pending, 2 awaiting a response, 3 active. */
    @JvmStatic external fun status(handle: Long): Int
    @JvmStatic external fun isReady(handle: Long): Boolean
    @JvmStatic external fun privacyCode(handle: Long): String?
    @JvmStatic external fun verificationCode(handle: Long, userId: Long): String
    @JvmStatic external fun encryptOpus(handle: Long, packet: ByteArray): ByteArray
    /** One H.264 frame, with start codes. */
    @JvmStatic external fun encryptH264(handle: Long, frame: ByteArray): ByteArray
    /** [mediaType] is 0 for audio, 1 for video. */
    @JvmStatic external fun decrypt(handle: Long, userId: Long, mediaType: Int, packet: ByteArray): ByteArray
    @JvmStatic external fun setPassthrough(handle: Long, on: Boolean, expirySecs: Int)
    @JvmStatic external fun userIds(handle: Long): LongArray?

    /** The newest DAVE protocol version the library speaks. */
    const val MAX_PROTOCOL = 1

    /**
     * Checks the library works on this phone: starts a session and makes a key package, which runs
     * the MLS cryptography end to end. Returns null when it works, else why not.
     */
    fun selfTest(): String? {
        if (!available) return "The voice library isn't built for this phone."
        return runCatching {
            val h = create(MAX_PROTOCOL, 1L, 2L)
            try {
                val kp = createKeyPackage(h)
                if (kp.size < 64) "Key package too small (${kp.size} bytes)" else null
            } finally {
                free(h)
            }
        }.getOrElse { it.message ?: it.toString() }
    }
}
