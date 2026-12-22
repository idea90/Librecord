//! Discord voice UDP encryption: RTP packets sealed with one of the two "rtpsize" AEAD modes.
//!
//! Packet layout: `[RTP header][ciphertext + 16-byte tag][4-byte big-endian nonce counter]`.
//! The counter is copied to the start of a zeroed 12-byte (AES-GCM) or 24-byte (XChaCha20) nonce.
//! The header, up to and including the extension preamble, is the associated data; the extension
//! body is encrypted and so sits at the front of the decrypted plaintext.

use aes_gcm::aead::{Aead, KeyInit, Payload};
use aes_gcm::Aes256Gcm;
use chacha20poly1305::XChaCha20Poly1305;

pub const MODE_AES: i32 = 0;
pub const MODE_XCHACHA: i32 = 1;

const TAG: usize = 16;
const FIXED_HEADER: usize = 12;

/// A voice cipher. Immutable once built, so it can be shared across threads.
pub enum Cipher {
    Aes(Aes256Gcm),
    XChaCha(XChaCha20Poly1305),
}

impl Cipher {
    pub fn new(mode: i32, key: &[u8]) -> Result<Cipher, String> {
        if key.len() != 32 {
            return Err(format!("voice key must be 32 bytes, got {}", key.len()));
        }
        match mode {
            MODE_AES => Aes256Gcm::new_from_slice(key).map(Cipher::Aes).map_err(|e| e.to_string()),
            MODE_XCHACHA => XChaCha20Poly1305::new_from_slice(key).map(Cipher::XChaCha).map_err(|e| e.to_string()),
            _ => Err(format!("unknown voice encryption mode {mode}")),
        }
    }

    fn open(&self, nonce_counter: &[u8], aad: &[u8], ct: &[u8]) -> Result<Vec<u8>, String> {
        let p = Payload { msg: ct, aad };
        match self {
            Cipher::Aes(c) => {
                let mut n = [0u8; 12];
                n[..4].copy_from_slice(nonce_counter);
                c.decrypt((&n).into(), p).map_err(|_| "authentication failed".to_string())
            }
            Cipher::XChaCha(c) => {
                let mut n = [0u8; 24];
                n[..4].copy_from_slice(nonce_counter);
                c.decrypt((&n).into(), p).map_err(|_| "authentication failed".to_string())
            }
        }
    }

    fn seal(&self, nonce_counter: &[u8], aad: &[u8], msg: &[u8]) -> Result<Vec<u8>, String> {
        let p = Payload { msg, aad };
        match self {
            Cipher::Aes(c) => {
                let mut n = [0u8; 12];
                n[..4].copy_from_slice(nonce_counter);
                c.encrypt((&n).into(), p).map_err(|_| "encryption failed".to_string())
            }
            Cipher::XChaCha(c) => {
                let mut n = [0u8; 24];
                n[..4].copy_from_slice(nonce_counter);
                c.encrypt((&n).into(), p).map_err(|_| "encryption failed".to_string())
            }
        }
    }

    /// Decrypts a received RTP packet and returns the media payload (extension body removed).
    pub fn decrypt_rtp(&self, packet: &[u8]) -> Result<Vec<u8>, String> {
        if packet.len() < FIXED_HEADER {
            return Err("packet shorter than an RTP header".into());
        }
        let b0 = packet[0];
        if b0 >> 6 != 2 {
            return Err("not an RTP version 2 packet".into());
        }
        let mut header_len = FIXED_HEADER + 4 * (b0 & 0x0F) as usize;
        let has_ext = b0 & 0x10 != 0;
        if has_ext {
            header_len += 4;
        }
        // Header, then at least a tag, then the 4-byte nonce counter.
        if packet.len() < header_len + TAG + 4 {
            return Err("packet too short".into());
        }
        let ext_body = if has_ext {
            let w = u16::from_be_bytes([packet[header_len - 2], packet[header_len - 1]]) as usize;
            w * 4
        } else {
            0
        };
        let (rest, counter) = packet.split_at(packet.len() - 4);
        let (aad, ct) = rest.split_at(header_len);
        let plain = self.open(counter, aad, ct)?;
        if plain.len() < ext_body {
            return Err("extension longer than payload".into());
        }
        Ok(plain[ext_body..].to_vec())
    }

    /// Decrypts a received RTCP packet: its first 8 bytes are clear, the rest is sealed. Returns both.
    pub fn decrypt_rtcp(&self, packet: &[u8]) -> Result<Vec<u8>, String> {
        const CLEAR: usize = 8;
        if packet.len() < CLEAR + TAG + 4 {
            return Err("packet too short".into());
        }
        let (rest, counter) = packet.split_at(packet.len() - 4);
        let (aad, ct) = rest.split_at(CLEAR);
        let mut out = aad.to_vec();
        out.extend(self.open(counter, aad, ct)?);
        Ok(out)
    }

    /// Builds an outgoing packet from its clear header, a payload and a nonce counter. The header is
    /// 12 bytes for RTP, 16 with an extension preamble, and 8 for RTCP.
    pub fn encrypt_rtp(&self, header: &[u8], payload: &[u8], nonce: u32) -> Result<Vec<u8>, String> {
        if !matches!(header.len(), 8 | 12 | 16) {
            return Err(format!("header must be 8, 12 or 16 bytes, got {}", header.len()));
        }
        let counter = nonce.to_be_bytes();
        let sealed = self.seal(&counter, header, payload)?;
        let mut out = Vec::with_capacity(header.len() + sealed.len() + 4);
        out.extend_from_slice(header);
        out.extend_from_slice(&sealed);
        out.extend_from_slice(&counter);
        Ok(out)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const KEY: [u8; 32] = [7; 32];
    const HEADER: [u8; 12] = [0x80, 0x78, 0, 1, 0, 0, 0, 2, 0, 0, 0, 3];

    fn both() -> [Cipher; 2] {
        [Cipher::new(MODE_AES, &KEY).unwrap(), Cipher::new(MODE_XCHACHA, &KEY).unwrap()]
    }

    #[test]
    fn round_trip() {
        for c in both() {
            let pkt = c.encrypt_rtp(&HEADER, b"opus frame", 0xDEADBEEF).unwrap();
            assert_eq!(&pkt[..12], &HEADER);
            assert_eq!(&pkt[pkt.len() - 4..], &0xDEADBEEFu32.to_be_bytes());
            assert_eq!(c.decrypt_rtp(&pkt).unwrap(), b"opus frame");
        }
    }

    #[test]
    fn extension_and_rtcp_round_trip() {
        for c in both() {
            let mut h = HEADER.to_vec();
            h[0] = 0x90;
            h.extend([0xBE, 0xDE, 0, 1]);
            let pkt = c.encrypt_rtp(&h, b"\x62\0\0\0video", 9).unwrap();
            assert_eq!(c.decrypt_rtp(&pkt).unwrap(), b"video");
            let head = [0x80, 200, 0, 6, 0, 0, 0, 1];
            let pkt = c.encrypt_rtp(&head, &[5; 20], 10).unwrap();
            assert_eq!(c.decrypt_rtcp(&pkt).unwrap(), [&head[..], &[5; 20]].concat());
        }
    }

    #[test]
    fn tamper_fails() {
        for c in both() {
            let mut pkt = c.encrypt_rtp(&HEADER, b"opus frame", 5).unwrap();
            pkt[13] ^= 1;
            assert!(c.decrypt_rtp(&pkt).is_err());
        }
    }

    #[test]
    fn csrc_and_extension_stripped() {
        for c in both() {
            let mut aad = vec![0x80 | 0x10 | 2, 0x78, 0, 9, 0, 0, 0, 1, 0, 0, 0, 2];
            aad.extend_from_slice(&[1, 1, 1, 1, 2, 2, 2, 2]); // two CSRCs
            aad.extend_from_slice(&[0xBE, 0xDE, 0, 2]); // extension preamble: 2 words
            let ext = [9u8; 8];
            let mut plain = ext.to_vec();
            plain.extend_from_slice(b"media");
            let counter = 42u32.to_be_bytes();
            let sealed = c.seal(&counter, &aad, &plain).unwrap();
            let mut pkt = aad.clone();
            pkt.extend_from_slice(&sealed);
            pkt.extend_from_slice(&counter);
            assert_eq!(c.decrypt_rtp(&pkt).unwrap(), b"media");
        }
    }

    #[test]
    fn malformed_is_err() {
        for c in both() {
            assert!(c.decrypt_rtp(&[]).is_err());
            assert!(c.decrypt_rtp(&[0x80; 11]).is_err());
            assert!(c.decrypt_rtp(&[0x80; 31]).is_err());
            assert!(c.decrypt_rtp(&[0x00; 64]).is_err());
            // Extension bit and CSRC count claiming more than the packet holds.
            assert!(c.decrypt_rtp(&[0x9F; 40]).is_err());
            assert!(c.decrypt_rtp(&[0x90; 40]).is_err());
            assert!(c.encrypt_rtp(&[0; 5], b"x", 0).is_err());
        }
        assert!(Cipher::new(MODE_AES, &[0; 16]).is_err());
        assert!(Cipher::new(9, &KEY).is_err());
    }
}
