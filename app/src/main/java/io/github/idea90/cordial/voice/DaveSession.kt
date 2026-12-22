package io.github.idea90.cordial.voice

import android.util.Log

/**
 * The end-to-end encryption side of one call: joining the call's MLS group, following its
 * transitions, and encrypting and decrypting audio frames.
 *
 * Follows Discord's voice docs (DAVE section) and the flow of discord.js's DAVESession, which uses
 * the same `davey` library. Every method runs under this object's lock: the voice WebSocket thread
 * drives the handshake while audio threads encrypt and decrypt.
 */
class DaveSession(
    @Volatile var protocolVersion: Int,
    private val userId: Long,
    private val channelId: Long,
    /** Sends a JSON op to the voice server. */
    private val sendJson: (op: Int, d: org.json.JSONObject) -> Unit,
    /** Sends a binary op to the voice server. */
    private val sendBinary: (op: Int, payload: ByteArray) -> Unit,
) {
    private var handle = 0L
    /** Transition id to the protocol version it moves to. */
    private val pending = HashMap<Int, Int>()
    /** True while the call isn't end-to-end encrypted (it started without it, or went down to v0). */
    private var downgraded = protocolVersion == 0
    private var lastTransition: Int? = null
    private var reinitializing = false
    private var failures = 0

    /** Whether frames are end-to-end encrypted right now. */
    val active: Boolean @Synchronized get() = handle != 0L && protocolVersion != 0 && !downgraded && Dave.isReady(handle)

    /** The call's privacy code (the same for everyone in the call), or null before there's a group. */
    val privacyCode: String? @Synchronized get() = if (handle == 0L || protocolVersion == 0) null else runCatching { Dave.privacyCode(handle) }.getOrNull()

    /** People in the encrypted group, including you. */
    val memberCount: Int @Synchronized get() = if (handle == 0L) 0 else runCatching { Dave.userIds(handle)?.size ?: 0 }.getOrDefault(0)

    @Synchronized
    fun start() = reinit()

    @Synchronized
    fun close() {
        if (handle != 0L) {
            runCatching { Dave.reset(handle) }
            Dave.free(handle)
            handle = 0L
        }
    }

    /** Starts over with a fresh group state and sends a new key package (op 26). */
    private fun reinit() {
        pending.clear()
        if (protocolVersion > 0) {
            if (handle != 0L) Dave.reinit(handle, protocolVersion, userId, channelId)
            else handle = Dave.create(protocolVersion, userId, channelId)
            // When upgrading, unencrypted audio still flows until the transition runs.
            if (downgraded) Dave.setPassthrough(handle, true, 0)
            sendBinary(26, Dave.createKeyPackage(handle))
            debug("session ready for v$protocolVersion, key package sent")
        } else if (handle != 0L) {
            Dave.reset(handle)
            Dave.setPassthrough(handle, true, 0)
            debug("session reset")
        }
    }

    /** Op 25: the voice server's identity, which the group has to include. */
    @Synchronized
    fun onExternalSender(payload: ByteArray) {
        if (handle == 0L) return
        runCatching { Dave.setExternalSender(handle, payload) }.onFailure { debug("external sender failed: ${it.message}") }
    }

    /** Op 27: people to add to or remove from the group. Answers with op 28 (commit, plus welcome). */
    @Synchronized
    fun onProposals(payload: ByteArray, connected: Collection<String>) {
        if (handle == 0L || payload.isEmpty()) return
        val op = payload[0].toInt() and 0xFF
        val ids = (connected.mapNotNull { it.toLongOrNull() } + userId).distinct().toLongArray()
        val out = runCatching { Dave.processProposals(handle, op, payload.copyOfRange(1, payload.size), ids) }
            .onFailure { debug("proposals failed: ${it.message}") }.getOrNull() ?: return
        sendBinary(28, if (out.size > 1) out[0] + out[1] else out[0])
        debug("proposals processed, commit sent")
    }

    /** Op 29: a commit to apply for an upcoming transition. */
    @Synchronized
    fun onCommit(payload: ByteArray) {
        if (handle == 0L || payload.size < 2) return
        val tid = u16(payload)
        try {
            if (!Dave.processCommit(handle, payload.copyOfRange(2, payload.size))) {
                debug("commit ignored ($tid)")
                return
            }
            joined(tid)
        } catch (e: Exception) {
            debug("commit failed ($tid): ${e.message}")
            recover(tid)
        }
    }

    /** Op 30: we've been added to the group. */
    @Synchronized
    fun onWelcome(payload: ByteArray, connected: Collection<String>) {
        if (handle == 0L || payload.size < 2) return
        val tid = u16(payload)
        try {
            val ids = (connected.mapNotNull { it.toLongOrNull() } + userId).distinct().toLongArray()
            Dave.processWelcome(handle, payload.copyOfRange(2, payload.size), ids)
            joined(tid)
        } catch (e: Exception) {
            debug("welcome failed ($tid): ${e.message}")
            recover(tid)
        }
    }

    /** After a commit or welcome: get ready for the transition and tell the server (op 23). */
    private fun joined(tid: Int) {
        Dave.prepareTransition(handle, tid, protocolVersion)
        if (tid == 0) {
            reinitializing = false
            lastTransition = 0
        } else {
            pending[tid] = protocolVersion
            sendJson(23, org.json.JSONObject().put("transition_id", tid))
        }
        debug("group updated (transition $tid), ${memberCountUnlocked()} in group")
    }

    /** Op 21: a transition is coming (to [version]; 0 means encryption is being turned off). */
    @Synchronized
    fun onPrepareTransition(tid: Int, version: Int) {
        pending[tid] = version
        val ok = handle == 0L || runCatching { Dave.prepareTransition(handle, tid, version) }.isSuccess
        if (!ok) { debug("prepare transition $tid failed"); return }
        if (version == 0 && handle != 0L) Dave.setPassthrough(handle, true, 0)
        // Transition 0 is a (re)start and runs at once; others wait for the server's go.
        if (tid == 0) execute(0) else sendJson(23, org.json.JSONObject().put("transition_id", tid))
    }

    /** Op 22: everyone's ready, switch over now. */
    @Synchronized
    fun onExecuteTransition(tid: Int) = execute(tid)

    private fun execute(tid: Int) {
        val version = pending[tid] ?: run { debug("execute $tid, but it isn't pending"); return }
        // davey already ran transition 0 when it was prepared.
        if (tid != 0 && handle != 0L) {
            val ok = runCatching { Dave.executeTransition(handle, tid) }.getOrDefault(false)
            if (!ok) { pending.remove(tid); debug("transition $tid didn't run"); return }
        }
        val old = protocolVersion
        protocolVersion = version
        if (old != version && version == 0) {
            downgraded = true
        } else if (tid > 0 && downgraded) {
            downgraded = false
            if (handle != 0L) Dave.setPassthrough(handle, false, TRANSITION_EXPIRY)
        }
        reinitializing = false
        lastTransition = tid
        pending.remove(tid)
        debug("transition $tid done (v$old → v$version)")
    }

    /** Op 24: a new group (epoch 1) or a protocol change is coming. */
    @Synchronized
    fun onPrepareEpoch(epoch: Int, version: Int) {
        if (epoch == 1) {
            protocolVersion = version
            reinit()
        }
    }

    /** A commit or welcome we couldn't use: tell the server (op 31) and start over. */
    private fun recover(tid: Int) {
        reinitializing = true
        failures = 0
        sendJson(31, org.json.JSONObject().put("transition_id", tid))
        runCatching { reinit() }.onFailure { debug("reinit failed: ${it.message}") }
    }

    /**
     * Encrypts an Opus frame for sending. Returns it unchanged when the call isn't encrypted, or
     * null when it must be dropped (just welcomed, keys not in use yet).
     */
    @Synchronized
    fun encrypt(opus: ByteArray): ByteArray? {
        if (opus.contentEquals(SILENCE)) return opus
        // Plain only when the call really isn't end-to-end encrypted.
        if (protocolVersion == 0 || downgraded) return opus
        // Encrypted call but no group keys yet (or no session): drop, never leak plain audio.
        if (handle == 0L || !Dave.isReady(handle)) return null
        return runCatching { Dave.encryptOpus(handle, opus) }.getOrNull()
    }

    /** Encrypts a video frame for sending, by the same rules as [encrypt]. */
    @Synchronized
    fun encryptVideo(frame: ByteArray): ByteArray? {
        if (protocolVersion == 0 || downgraded) return frame
        if (handle == 0L || !Dave.isReady(handle)) return null
        return runCatching { Dave.encryptH264(handle, frame) }.getOrNull()
    }

    /** Decrypts a frame from [sender]. Null means drop it (keys not ready, or it failed). */
    @Synchronized
    fun decrypt(sender: Long, frame: ByteArray): ByteArray? {
        if (frame.contentEquals(SILENCE)) return frame
        // No session (closed, or it failed to start): plain frames only, never ciphertext.
        if (handle == 0L) return if (protocolVersion == 0 && !isDaveFrame(frame)) frame else null
        val available = protocolVersion != 0 && !downgraded
        // Before the group is ready, only plain (non-DAVE) frames from an unencrypted call get through.
        if (!Dave.isReady(handle)) return if (available || isDaveFrame(frame)) null else frame
        return try {
            Dave.decrypt(handle, sender, 0, frame).also { failures = 0 }
        } catch (e: Exception) {
            if (available && !reinitializing && pending.isEmpty()) {
                failures++
                if (failures > FAILURE_TOLERANCE) lastTransition?.let { recover(it) }
            }
            null
        }
    }

    private fun memberCountUnlocked() = runCatching { Dave.userIds(handle)?.size ?: 0 }.getOrDefault(0)

    private fun u16(b: ByteArray) = ((b[0].toInt() and 0xFF) shl 8) or (b[1].toInt() and 0xFF)

    private fun isDaveFrame(f: ByteArray) = f.size > 2 && f[f.size - 1] == 0xFA.toByte() && f[f.size - 2] == 0xFA.toByte()

    private fun debug(s: String) = Log.d("Dave", s)

    companion object {
        /** Seconds the old keys keep working after a transition. */
        const val TRANSITION_EXPIRY = 10
        const val FAILURE_TOLERANCE = 36
        /** Opus silence, which is never encrypted. */
        val SILENCE = byteArrayOf(0xF8.toByte(), 0xFF.toByte(), 0xFE.toByte())
    }
}
