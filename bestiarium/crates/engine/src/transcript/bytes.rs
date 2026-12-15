use serde::de::Error as _;
use serde::{Deserialize, Deserializer, Serialize, Serializer};
use std::fmt;

/// Fixed-size bytes that are written as a hex string: hashes, keys and signatures.
#[derive(Clone, Copy, PartialEq, Eq)]
pub struct Bytes<const N: usize>(pub [u8; N]);

impl<const N: usize> From<[u8; N]> for Bytes<N> {
    fn from(bytes: [u8; N]) -> Self {
        Bytes(bytes)
    }
}

impl<const N: usize> fmt::Debug for Bytes<N> {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        self.0.iter().try_for_each(|byte| write!(f, "{byte:02x}"))
    }
}

impl<const N: usize> Serialize for Bytes<N> {
    fn serialize<S: Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
        serializer.serialize_str(&format!("{self:?}"))
    }
}

impl<'de, const N: usize> Deserialize<'de> for Bytes<N> {
    fn deserialize<D: Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
        let hex = String::deserialize(deserializer)?;
        let wrong = || D::Error::custom(format!("expected {N} bytes as hex"));
        if hex.len() != 2 * N || !hex.is_ascii() {
            return Err(wrong());
        }
        let mut bytes = [0u8; N];
        for (byte, pair) in bytes.iter_mut().zip(hex.as_bytes().chunks(2)) {
            let pair = std::str::from_utf8(pair).map_err(|_| wrong())?;
            *byte = u8::from_str_radix(pair, 16).map_err(|_| wrong())?;
        }
        Ok(Bytes(bytes))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn bytes_are_written_as_hex_and_read_back() {
        let bytes = Bytes([0x00, 0x0f, 0xa0, 0xff]);
        let json = serde_json::to_string(&bytes).unwrap();
        assert_eq!(json, r#""000fa0ff""#);
        assert_eq!(serde_json::from_str::<Bytes<4>>(&json).unwrap(), bytes);
    }

    #[test]
    fn a_wrong_length_or_a_non_hex_digit_is_refused() {
        assert!(serde_json::from_str::<Bytes<4>>(r#""000fa0""#).is_err());
        assert!(serde_json::from_str::<Bytes<4>>(r#""000fa0zz""#).is_err());
    }
}
