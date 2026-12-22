//! Discord's voice end-to-end encryption (DAVE), for Librecord's Kotlin side.
//!
//! A thin JNI layer over the `davey` crate. Each session lives on the Rust heap; Kotlin holds its
//! address as a `long` handle and must call `free` once. Errors come back as Java exceptions
//! (`IllegalStateException` with the reason), and Rust panics are caught so they never cross into
//! the JVM.

mod opus_codec;
mod transport;
mod zstd_stream;

use std::num::NonZeroU16;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::sync::Mutex;

use davey::{Codec, DaveSession, MediaType, ProposalsOperationType};
use jni::objects::{JByteArray, JClass, JLongArray, JObject};
use jni::sys::{jboolean, jbyteArray, jint, jlong, jlongArray, jobjectArray, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;

/// A session behind a lock: audio is decrypted on one thread while the gateway handles another.
type Handle = Mutex<DaveSession>;

fn session<'a>(h: jlong) -> Result<&'a Handle, String> {
    if h == 0 {
        return Err("DAVE session is closed".into());
    }
    // SAFETY: `h` came from `Box::into_raw` in `create` and stays valid until `free`.
    Ok(unsafe { &*(h as *const Handle) })
}

/// Runs `f`, turning errors and panics into a Java exception and `fallback`.
fn guard<T>(env: &mut JNIEnv, fallback: T, f: impl FnOnce(&mut JNIEnv) -> Result<T, String>) -> T {
    let r = catch_unwind(AssertUnwindSafe(|| f(env)));
    let msg = match r {
        Ok(Ok(v)) => return v,
        Ok(Err(e)) => e,
        Err(p) => p
            .downcast_ref::<&str>()
            .map(|s| s.to_string())
            .or_else(|| p.downcast_ref::<String>().cloned())
            .unwrap_or_else(|| "DAVE panicked".into()),
    };
    if !env.exception_check().unwrap_or(false) {
        let _ = env.throw_new("java/lang/IllegalStateException", msg);
    }
    fallback
}

fn err(e: impl std::fmt::Display) -> String {
    e.to_string()
}

fn version(v: jint) -> Result<NonZeroU16, String> {
    u16::try_from(v).ok().and_then(NonZeroU16::new).ok_or_else(|| format!("bad DAVE protocol version {v}"))
}

fn bytes(env: &JNIEnv, a: &JByteArray) -> Result<Vec<u8>, String> {
    env.convert_byte_array(a).map_err(err)
}

fn out_bytes(env: &JNIEnv, b: &[u8]) -> Result<jbyteArray, String> {
    Ok(env.byte_array_from_slice(b).map_err(err)?.into_raw())
}

fn user_ids(env: &JNIEnv, a: &JLongArray) -> Result<Option<Vec<u64>>, String> {
    if a.is_null() {
        return Ok(None);
    }
    let n = env.get_array_length(a).map_err(err)? as usize;
    let mut v = vec![0i64; n];
    env.get_long_array_region(a, 0, &mut v).map_err(err)?;
    Ok(Some(v.into_iter().map(|x| x as u64).collect()))
}

fn media(t: jint) -> MediaType {
    if t == 1 { MediaType::VIDEO } else { MediaType::AUDIO }
}

fn lock(h: &Handle) -> std::sync::MutexGuard<'_, DaveSession> {
    h.lock().unwrap_or_else(|p| p.into_inner())
}

#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Dave_create(
    mut env: JNIEnv, _: JClass, protocol: jint, user_id: jlong, channel_id: jlong,
) -> jlong {
    guard(&mut env, 0, |_| {
        let s = DaveSession::new(version(protocol)?, user_id as u64, channel_id as u64, None).map_err(err)?;
        Ok(Box::into_raw(Box::new(Mutex::new(s))) as jlong)
    })
}

#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Dave_free(_: JNIEnv, _: JClass, h: jlong) {
    if h != 0 {
        // SAFETY: see `session`; Kotlin zeroes its handle after this.
        let _ = catch_unwind(|| drop(unsafe { Box::from_raw(h as *mut Handle) }));
    }
}

#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Dave_reinit(
    mut env: JNIEnv, _: JClass, h: jlong, protocol: jint, user_id: jlong, channel_id: jlong,
) {
    guard(&mut env, (), |_| {
        lock(session(h)?).reinit(version(protocol)?, user_id as u64, channel_id as u64, None).map_err(err)
    })
}

#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Dave_reset(mut env: JNIEnv, _: JClass, h: jlong) {
    guard(&mut env, (), |_| lock(session(h)?).reset().map_err(err))
}

#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Dave_setExternalSender(
    mut env: JNIEnv, _: JClass, h: jlong, data: JByteArray,
) {
    guard(&mut env, (), |env| {
        let d = bytes(env, &data)?;
        lock(session(h)?).set_external_sender(&d).map_err(err)
    })
}

#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Dave_createKeyPackage(
    mut env: JNIEnv, _: JClass, h: jlong,
) -> jbyteArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let kp = lock(session(h)?).create_key_package().map_err(err)?;
        out_bytes(env, &kp)
    })
}

/// Returns null when there's nothing to send, else `[commit]` or `[commit, welcome]`.
#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Dave_processProposals(
    mut env: JNIEnv, _: JClass, h: jlong, op: jint, proposals: JByteArray, expected: JLongArray,
) -> jobjectArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let p = bytes(env, &proposals)?;
        let ids = user_ids(env, &expected)?;
        let op = if op == 1 { ProposalsOperationType::REVOKE } else { ProposalsOperationType::APPEND };
        let cw = lock(session(h)?).process_proposals(op, &p, ids.as_deref()).map_err(err)?;
        let Some(cw) = cw else { return Ok(std::ptr::null_mut()) };
        let n = if cw.welcome.is_some() { 2 } else { 1 };
        let arr = env.new_object_array(n, "[B", JObject::null()).map_err(err)?;
        let c = env.byte_array_from_slice(&cw.commit).map_err(err)?;
        env.set_object_array_element(&arr, 0, c).map_err(err)?;
        if let Some(w) = cw.welcome {
            let w = env.byte_array_from_slice(&w).map_err(err)?;
            env.set_object_array_element(&arr, 1, w).map_err(err)?;
        }
        Ok(arr.into_raw())
    })
}

#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Dave_processWelcome(
    mut env: JNIEnv, _: JClass, h: jlong, welcome: JByteArray, recognized: JLongArray,
) {
    guard(&mut env, (), |env| {
        let w = bytes(env, &welcome)?;
        let ids = user_ids(env, &recognized)?;
        lock(session(h)?).process_welcome(&w, ids.as_deref()).map_err(err)
    })
}

#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Dave_processCommit(
    mut env: JNIEnv, _: JClass, h: jlong, commit: JByteArray,
) -> jboolean {
    guard(&mut env, JNI_FALSE, |env| {
        let c = bytes(env, &commit)?;
        let ok = lock(session(h)?).process_commit(&c).map_err(err)?;
        Ok(if ok { JNI_TRUE } else { JNI_FALSE })
    })
}

#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Dave_prepareTransition(
    mut env: JNIEnv, _: JClass, h: jlong, transition: jint, protocol: jint,
) {
    guard(&mut env, (), |_| {
        lock(session(h)?).prepare_transition(transition as u16, protocol as u16).map_err(err)
    })
}

#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Dave_executeTransition(
    mut env: JNIEnv, _: JClass, h: jlong, transition: jint,
) -> jboolean {
    guard(&mut env, JNI_FALSE, |_| {
        let ok = lock(session(h)?).execute_transition(transition as u16).map_err(err)?;
        Ok(if ok { JNI_TRUE } else { JNI_FALSE })
    })
}

/// 0 inactive, 1 pending, 2 awaiting response, 3 active.
#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Dave_status(mut env: JNIEnv, _: JClass, h: jlong) -> jint {
    guard(&mut env, 0, |_| Ok(lock(session(h)?).status() as jint))
}

#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Dave_isReady(mut env: JNIEnv, _: JClass, h: jlong) -> jboolean {
    guard(&mut env, JNI_FALSE, |_| Ok(if lock(session(h)?).is_ready() { JNI_TRUE } else { JNI_FALSE }))
}

/// The call's privacy code people can compare, or null before the group is set up.
#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Dave_privacyCode(mut env: JNIEnv, _: JClass, h: jlong) -> jstring {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let code = lock(session(h)?).voice_privacy_code().map(str::to_owned);
        match code.filter(|c| !c.is_empty()) {
            Some(c) => Ok(env.new_string(c).map_err(err)?.into_raw()),
            None => Ok(std::ptr::null_mut()),
        }
    })
}

#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Dave_verificationCode(
    mut env: JNIEnv, _: JClass, h: jlong, user_id: jlong,
) -> jstring {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let code = lock(session(h)?).get_verification_code(user_id as u64).map_err(err)?;
        Ok(env.new_string(code).map_err(err)?.into_raw())
    })
}

#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Dave_encryptOpus(
    mut env: JNIEnv, _: JClass, h: jlong, packet: JByteArray,
) -> jbyteArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let p = bytes(env, &packet)?;
        let out = lock(session(h)?).encrypt_opus(&p).map_err(err)?.into_owned();
        out_bytes(env, &out)
    })
}

/// `media` is 0 for audio, 1 for video.
#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Dave_decrypt(
    mut env: JNIEnv, _: JClass, h: jlong, user_id: jlong, media_type: jint, packet: JByteArray,
) -> jbyteArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let p = bytes(env, &packet)?;
        let out = lock(session(h)?).decrypt(user_id as u64, media(media_type), &p).map_err(err)?;
        out_bytes(env, &out)
    })
}

#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Dave_setPassthrough(
    mut env: JNIEnv, _: JClass, h: jlong, on: jboolean, expiry_secs: jint,
) {
    guard(&mut env, (), |_| {
        let exp = if expiry_secs > 0 { Some(expiry_secs as u32) } else { None };
        lock(session(h)?).set_passthrough_mode(on != JNI_FALSE, exp);
        Ok(())
    })
}

/// Everyone in the encrypted group, or null before there is one.
#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Dave_userIds(mut env: JNIEnv, _: JClass, h: jlong) -> jlongArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let Some(ids) = lock(session(h)?).get_user_ids() else { return Ok(std::ptr::null_mut()) };
        let v: Vec<i64> = ids.into_iter().map(|x| x as i64).collect();
        let arr = env.new_long_array(v.len() as i32).map_err(err)?;
        env.set_long_array_region(&arr, 0, &v).map_err(err)?;
        Ok(arr.into_raw())
    })
}

// ---- Voice transport (UDP/RTP) encryption: Kotlin `Transport` ----
//
// A `Cipher` never changes after `open`, so one handle is safe to share across threads (the
// receive and send loops need no lock).

fn cipher<'a>(h: jlong) -> Result<&'a transport::Cipher, String> {
    if h == 0 {
        return Err("voice cipher is closed".into());
    }
    // SAFETY: `h` came from `Box::into_raw` in `Transport_open` and stays valid until `free`.
    Ok(unsafe { &*(h as *const transport::Cipher) })
}

#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Transport_open(
    mut env: JNIEnv, _: JClass, mode: jint, key: JByteArray,
) -> jlong {
    guard(&mut env, 0, |env| {
        let k = bytes(env, &key)?;
        let c = transport::Cipher::new(mode, &k)?;
        Ok(Box::into_raw(Box::new(c)) as jlong)
    })
}

#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Transport_free(_: JNIEnv, _: JClass, h: jlong) {
    if h != 0 {
        // SAFETY: see `cipher`; Kotlin zeroes its handle after this.
        let _ = catch_unwind(|| drop(unsafe { Box::from_raw(h as *mut transport::Cipher) }));
    }
}

/// Decrypts the first `length` bytes of `packet`. Null when the packet doesn't authenticate:
/// stray or damaged UDP packets are normal, so that is not an exception.
#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Transport_decryptRtp(
    mut env: JNIEnv, _: JClass, h: jlong, packet: JByteArray, length: jint,
) -> jbyteArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let c = cipher(h)?;
        let p = bytes(env, &packet)?;
        let n = usize::try_from(length).unwrap_or(0).min(p.len());
        match c.decrypt_rtp(&p[..n]) {
            Ok(out) => out_bytes(env, &out),
            Err(_) => Ok(std::ptr::null_mut()),
        }
    })
}

#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Transport_encryptRtp(
    mut env: JNIEnv, _: JClass, h: jlong, header: JByteArray, payload: JByteArray, nonce: jint,
) -> jbyteArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let c = cipher(h)?;
        let hd = bytes(env, &header)?;
        let pl = bytes(env, &payload)?;
        let out = c.encrypt_rtp(&hd, &pl, nonce as u32)?;
        out_bytes(env, &out)
    })
}

/// End-to-end encrypts one H.264 frame (Annex B, with start codes).
#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Dave_encryptH264(
    mut env: JNIEnv, _: JClass, h: jlong, frame: JByteArray,
) -> jbyteArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let p = bytes(env, &frame)?;
        let out = lock(session(h)?).encrypt(MediaType::VIDEO, Codec::H264, &p).map_err(err)?.into_owned();
        out_bytes(env, &out)
    })
}

/// Like `decryptRtp`, for RTCP: returns the whole packet, decrypted, or null.
#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Transport_decryptRtcp(
    mut env: JNIEnv, _: JClass, h: jlong, packet: JByteArray, length: jint,
) -> jbyteArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let c = cipher(h)?;
        let p = bytes(env, &packet)?;
        let n = usize::try_from(length).unwrap_or(0).min(p.len());
        match c.decrypt_rtcp(&p[..n]) {
            Ok(out) => out_bytes(env, &out),
            Err(_) => Ok(std::ptr::null_mut()),
        }
    })
}
