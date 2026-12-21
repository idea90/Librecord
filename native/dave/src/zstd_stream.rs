//! zstd-stream decompression for Discord's gateway (`compress=zstd-stream`).
//!
//! One context lives as long as one gateway connection; every WebSocket message is fed through it
//! and comes out as one complete JSON message. A context is used by one thread at a time (OkHttp
//! delivers a socket's messages in order on one thread).

use jni::objects::{JByteArray, JClass};
use jni::sys::{jbyteArray, jlong};
use jni::JNIEnv;
use zstd::stream::raw::{Decoder, InBuffer, Operation, OutBuffer};

use crate::{err, guard};

/// Decompresses one gateway message (all of [input]) with a long-lived context.
pub fn decompress(d: &mut Decoder<'static>, input: &[u8], out: &mut Vec<u8>) -> Result<(), String> {
    out.clear();
    let mut src = InBuffer::around(input);
    let mut chunk = vec![0u8; 64 * 1024];
    loop {
        let mut dst = OutBuffer::around(&mut chunk[..]);
        d.run(&mut src, &mut dst).map_err(err)?;
        let n = dst.pos();
        out.extend_from_slice(&chunk[..n]);
        // Done once all input is used and the last call didn't fill the buffer (nothing held back).
        if src.pos() >= input.len() && n < chunk.len() {
            return Ok(());
        }
    }
}

fn ctx<'a>(h: jlong) -> Result<&'a mut Decoder<'static>, String> {
    if h == 0 {
        return Err("zstd context is closed".into());
    }
    // SAFETY: from Box::into_raw in `new`, used by one thread at a time until `free`.
    Ok(unsafe { &mut *(h as *mut Decoder<'static>) })
}

#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_net_Zstd_create(mut env: JNIEnv, _: JClass) -> jlong {
    guard(&mut env, 0, |_| {
        let d = Decoder::new().map_err(err)?;
        Ok(Box::into_raw(Box::new(d)) as jlong)
    })
}

#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_net_Zstd_free(_: JNIEnv, _: JClass, h: jlong) {
    if h != 0 {
        // SAFETY: see `ctx`; Kotlin forgets the handle after this.
        let _ = std::panic::catch_unwind(|| drop(unsafe { Box::from_raw(h as *mut Decoder<'static>) }));
    }
}

/// Decompresses one WebSocket message into the gateway's JSON bytes. Throws on corrupt data.
#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_net_Zstd_decompress(
    mut env: JNIEnv, _: JClass, h: jlong, data: JByteArray,
) -> jbyteArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let input = env.convert_byte_array(&data).map_err(err)?;
        let mut out = Vec::with_capacity(input.len() * 6);
        decompress(ctx(h)?, &input, &mut out)?;
        Ok(env.byte_array_from_slice(&out).map_err(err)?.into_raw())
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use zstd::stream::raw::Encoder;

    /// Compresses messages the way Discord does: one long frame, flushed after each message.
    fn stream(msgs: &[&[u8]]) -> Vec<Vec<u8>> {
        let mut e = Encoder::new(3).unwrap();
        msgs.iter()
            .map(|m| {
                let mut out = vec![0u8; m.len() + 1024];
                let mut src = InBuffer::around(m);
                let mut dst = OutBuffer::around(&mut out[..]);
                while src.pos() < m.len() {
                    e.run(&mut src, &mut dst).unwrap();
                }
                e.flush(&mut dst).unwrap();
                let n = dst.pos();
                out.truncate(n);
                out
            })
            .collect()
    }

    #[test]
    fn messages_come_out_whole_and_in_order() {
        let big: Vec<u8> = (0..300_000).map(|i| b"{\"op\":0,\"d\":{}}"[i % 15]).collect();
        let msgs: Vec<&[u8]> = vec![b"{\"op\":10}", &big, b"{\"op\":11}"];
        let mut d = Decoder::new().unwrap();
        let mut out = Vec::new();
        for (c, m) in stream(&msgs).iter().zip(&msgs) {
            decompress(&mut d, c, &mut out).unwrap();
            assert_eq!(&out[..], *m);
        }
    }

    #[test]
    fn garbage_is_an_error() {
        let mut d = Decoder::new().unwrap();
        let mut out = Vec::new();
        assert!(decompress(&mut d, b"definitely not zstd", &mut out).is_err());
    }
}
