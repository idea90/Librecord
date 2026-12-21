//! Opus (libopus, built from source and linked in statically) for voice: 48 kHz stereo, 20 ms frames.
//!
//! Decoders and encoders are not thread-safe; each is used from one thread only (Kotlin keeps them
//! on the playback or capture thread).

use jni::objects::{JByteArray, JClass, JShortArray};
use jni::sys::{jint, jlong};
use jni::JNIEnv;
use opus::{Application, Bitrate, Channels, Decoder, Encoder};

use crate::{err, guard};

const RATE: u32 = 48_000;
/// Largest frame Opus can produce: 120 ms at 48 kHz, per channel.
const MAX_SAMPLES: usize = 5760;
/// One 20 ms frame at 48 kHz, per channel: what Discord sends.
const FRAME_SAMPLES: usize = 960;

fn decoder<'a>(h: jlong) -> Result<&'a mut Decoder, String> {
    if h == 0 {
        return Err("Opus decoder is closed".into());
    }
    // SAFETY: from Box::into_raw in decoderNew, used by one thread until decoderFree.
    Ok(unsafe { &mut *(h as *mut Decoder) })
}

fn encoder<'a>(h: jlong) -> Result<&'a mut Encoder, String> {
    if h == 0 {
        return Err("Opus encoder is closed".into());
    }
    // SAFETY: from Box::into_raw in encoderNew, used by one thread until encoderFree.
    Ok(unsafe { &mut *(h as *mut Encoder) })
}

#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Opus_decoderNew(mut env: JNIEnv, _: JClass) -> jlong {
    guard(&mut env, 0, |_| {
        let d = Decoder::new(RATE, Channels::Stereo).map_err(err)?;
        Ok(Box::into_raw(Box::new(d)) as jlong)
    })
}

#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Opus_decoderFree(_: JNIEnv, _: JClass, h: jlong) {
    if h != 0 {
        // SAFETY: see `decoder`.
        let _ = std::panic::catch_unwind(|| drop(unsafe { Box::from_raw(h as *mut Decoder) }));
    }
}

/// Decodes [frame] into [out] (interleaved stereo), or conceals a lost frame when [frame] is null.
/// Returns samples per channel, or -1 when the frame couldn't be decoded.
#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Opus_decode(
    mut env: JNIEnv, _: JClass, h: jlong, frame: JByteArray, out: JShortArray,
) -> jint {
    guard(&mut env, -1, |env| {
        let d = decoder(h)?;
        let input = if frame.is_null() { Vec::new() } else { env.convert_byte_array(&frame).map_err(err)? };
        let cap = (env.get_array_length(&out).map_err(err)? as usize).min(MAX_SAMPLES * 2);
        // An empty input asks libopus for packet-loss concealment, which fills the whole buffer:
        // give it exactly one 20 ms frame of room, so a lost packet costs 20 ms, not 120.
        let room = if input.is_empty() { (FRAME_SAMPLES * 2).min(cap) } else { cap };
        let mut pcm = vec![0i16; room];
        let n = match d.decode(&input, &mut pcm, false) {
            Ok(n) => n,
            Err(_) => return Ok(-1),
        };
        env.set_short_array_region(&out, 0, &pcm[..n * 2]).map_err(err)?;
        Ok(n as jint)
    })
}

#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Opus_encoderNew(mut env: JNIEnv, _: JClass, bitrate: jint) -> jlong {
    guard(&mut env, 0, |_| {
        let mut e = Encoder::new(RATE, Channels::Stereo, Application::Voip).map_err(err)?;
        e.set_bitrate(Bitrate::Bits(bitrate.clamp(8_000, 512_000))).map_err(err)?;
        // Lets listeners rebuild a lost packet from the next one.
        e.set_inband_fec(true).map_err(err)?;
        e.set_packet_loss_perc(5).map_err(err)?;
        Ok(Box::into_raw(Box::new(e)) as jlong)
    })
}

#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Opus_encoderFree(_: JNIEnv, _: JClass, h: jlong) {
    if h != 0 {
        // SAFETY: see `encoder`.
        let _ = std::panic::catch_unwind(|| drop(unsafe { Box::from_raw(h as *mut Encoder) }));
    }
}

/// Encodes one 20 ms frame of interleaved stereo PCM (1920 shorts) into [out]; returns its length.
#[no_mangle]
pub extern "system" fn Java_io_github_idea90_cordial_voice_Opus_encode(
    mut env: JNIEnv, _: JClass, h: jlong, pcm: JShortArray, out: JByteArray,
) -> jint {
    guard(&mut env, -1, |env| {
        let e = encoder(h)?;
        let n = env.get_array_length(&pcm).map_err(err)? as usize;
        let mut input = vec![0i16; n];
        env.get_short_array_region(&pcm, 0, &mut input).map_err(err)?;
        let cap = env.get_array_length(&out).map_err(err)? as usize;
        let mut buf = vec![0u8; cap];
        let len = e.encode(&input, &mut buf).map_err(err)?;
        let signed: Vec<i8> = buf[..len].iter().map(|&b| b as i8).collect();
        env.set_byte_array_region(&out, 0, &signed).map_err(err)?;
        Ok(len as jint)
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn encode_decode_round_trip() {
        let mut e = Encoder::new(RATE, Channels::Stereo, Application::Voip).unwrap();
        let mut d = Decoder::new(RATE, Channels::Stereo).unwrap();
        let pcm: Vec<i16> = (0..1920).map(|i| ((i as f32 * 0.05).sin() * 8000.0) as i16).collect();
        let mut packet = vec![0u8; 4000];
        let len = e.encode(&pcm, &mut packet).unwrap();
        assert!(len > 0);
        let mut out = vec![0i16; MAX_SAMPLES * 2];
        assert_eq!(d.decode(&packet[..len], &mut out, false).unwrap(), 960);
        // Concealment of a lost frame gives a frame too.
        assert_eq!(d.decode(&[], &mut out[..FRAME_SAMPLES * 2], false).unwrap(), 960);
        // Discord's silence frame decodes.
        assert!(d.decode(&[0xF8, 0xFF, 0xFE], &mut out, false).unwrap() > 0);
    }
}
