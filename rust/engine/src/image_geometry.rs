//! Preflight image geometry without expanding sparse data or claiming CRC validation.
//! Format reference: AOSP system/core/libsparse/sparse_format.h (sparse v1).
use std::io::{Read, Seek, SeekFrom};

/// Returns the expanded image length and restores the caller's stream position.
/// Sparse header extensions and newer minor versions are accepted. Trailing bytes,
/// unknown chunks and malformed geometry are rejected before sending a DA command.
pub(crate) fn validate_image_geometry<R: Read + Seek>(
    image: &mut R,
    capacity: u64,
) -> Result<u64, String> {
    let original = image.stream_position().map_err(io_error)?;
    let result = inspect(image, capacity);
    image.seek(SeekFrom::Start(original)).map_err(io_error)?;
    result
}

fn io_error(error: std::io::Error) -> String {
    format!("Could not inspect image geometry: {error}")
}
fn u16le(bytes: &[u8], offset: usize) -> u16 {
    u16::from_le_bytes(bytes[offset..offset + 2].try_into().unwrap())
}
fn u32le(bytes: &[u8], offset: usize) -> u32 {
    u32::from_le_bytes(bytes[offset..offset + 4].try_into().unwrap())
}
fn inspect<R: Read + Seek>(image: &mut R, capacity: u64) -> Result<u64, String> {
    let size = image.seek(SeekFrom::End(0)).map_err(io_error)?;
    image.seek(SeekFrom::Start(0)).map_err(io_error)?;
    if size == 0 {
        return Err("Image file is empty".into());
    }
    let mut header = [0; 28];
    if size < 4 {
        if size > capacity {
            return Err("Image exceeds partition capacity".into());
        }
        return Ok(size);
    }
    image.read_exact(&mut header[..4]).map_err(io_error)?;
    if header[..4] != [0x3a, 0xff, 0x26, 0xed] {
        if size > capacity {
            return Err("Image exceeds partition capacity".into());
        }
        return Ok(size);
    }
    image.read_exact(&mut header[4..]).map_err(io_error)?;
    let file_header = u64::from(u16le(&header, 8));
    let chunk_header = u64::from(u16le(&header, 10));
    let block_size = u64::from(u32le(&header, 12));
    let blocks = u64::from(u32le(&header, 16));
    let chunks = u64::from(u32le(&header, 20));
    if u16le(&header, 4) != 1
        || file_header < 28
        || chunk_header < 12
        || file_header > size
        || block_size == 0
        || block_size % 4 != 0
        || blocks == 0
    {
        return Err("Invalid or unsupported Android sparse header".into());
    }
    let expanded = block_size
        .checked_mul(blocks)
        .ok_or("Sparse image size overflow")?;
    if expanded > capacity {
        return Err("Expanded sparse image exceeds partition capacity".into());
    }
    if chunks > (size - file_header) / chunk_header {
        return Err("Sparse chunk count exceeds image length".into());
    }
    let mut offset = file_header;
    let mut output_blocks = 0u64;
    for _ in 0..chunks {
        image.seek(SeekFrom::Start(offset)).map_err(io_error)?;
        let mut chunk = [0; 12];
        image.read_exact(&mut chunk).map_err(io_error)?;
        let kind = u16le(&chunk, 0);
        let count = u64::from(u32le(&chunk, 4));
        let total = u64::from(u32le(&chunk, 8));
        let payload = total
            .checked_sub(chunk_header)
            .ok_or("Sparse chunk header exceeds chunk length")?;
        let expected = match kind {
            0xcac1 => count
                .checked_mul(block_size)
                .ok_or("Sparse raw chunk size overflow")?,
            0xcac2 | 0xcac4 => 4,
            0xcac3 => 0,
            _ => return Err("Unknown Android sparse chunk type".into()),
        };
        if payload != expected {
            return Err("Sparse chunk payload length does not match its geometry".into());
        }
        offset = offset
            .checked_add(total)
            .ok_or("Sparse chunk offset overflow")?;
        if offset > size {
            return Err("Sparse chunk extends beyond image length".into());
        }
        // AOSP CRC chunks do not contribute output blocks regardless of chunk_sz.
        if kind != 0xcac4 {
            output_blocks = output_blocks
                .checked_add(count)
                .ok_or("Sparse block count overflow")?;
            if output_blocks > blocks {
                return Err("Sparse chunks exceed declared output size".into());
            }
        }
    }
    if output_blocks != blocks || offset != size {
        return Err("Sparse image has incomplete block accounting or trailing bytes".into());
    }
    Ok(expanded)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Cursor;

    /// Represents a huge raw file without allocating or writing its payload.
    struct LogicalRaw {
        length: u64,
        position: u64,
        bytes_read: usize,
    }

    impl Read for LogicalRaw {
        fn read(&mut self, buffer: &mut [u8]) -> std::io::Result<usize> {
            let count = (self.length - self.position).min(buffer.len() as u64) as usize;
            buffer[..count].fill(0x55);
            self.position += count as u64;
            self.bytes_read += count;
            Ok(count)
        }
    }

    impl Seek for LogicalRaw {
        fn seek(&mut self, from: SeekFrom) -> std::io::Result<u64> {
            let position = match from {
                SeekFrom::Start(position) => i128::from(position),
                SeekFrom::Current(delta) => i128::from(self.position) + i128::from(delta),
                SeekFrom::End(delta) => i128::from(self.length) + i128::from(delta),
            };
            self.position = u64::try_from(position)
                .map_err(|_| std::io::Error::from(std::io::ErrorKind::InvalidInput))?;
            Ok(self.position)
        }
    }

    #[test]
    fn raw_files_across_signed_and_unsigned_32_bit_boundaries_are_constant_space() {
        for length in [
            i32::MAX as u64,
            i32::MAX as u64 + 1,
            u32::MAX as u64,
            u32::MAX as u64 + 1,
            i64::MAX as u64,
            u64::MAX,
        ] {
            let mut file = LogicalRaw { length, position: 17, bytes_read: 0 };
            assert_eq!(validate_image_geometry(&mut file, length).unwrap(), length);
            assert_eq!(file.position, 17);
            assert_eq!(file.bytes_read, 4, "geometry inspection must not read a raw payload");
            assert!(validate_image_geometry(&mut file, length - 1).is_err());
            assert_eq!(file.position, 17);
            assert_eq!(file.bytes_read, 8);
        }
    }

    #[test]
    fn sparse_expansion_across_four_gib_and_near_u64_max_uses_64_bit_geometry() {
        for (block_size, blocks) in [
            (4096u32, 1_048_576u32),
            (4096, 1_048_577),
            (u32::MAX - 3, u32::MAX),
        ] {
            let mut bytes = sparse(0xcac3, blocks, &[]);
            bytes[12..16].copy_from_slice(&block_size.to_le_bytes());
            let expanded = u64::from(block_size) * u64::from(blocks);
            assert_eq!(bytes.len(), 40);
            assert_eq!(validate(bytes.clone(), expanded).unwrap(), expanded);
            assert!(validate(bytes, expanded - 1).is_err());
        }
    }

    #[test]
    fn generated_mixed_sparse_transcripts_preserve_exact_accounting_and_reject_damage() {
        let mut seed = 0x2026_1216_51a7_u64;
        let mut next = || {
            seed ^= seed << 13;
            seed ^= seed >> 7;
            seed ^= seed << 17;
            seed
        };
        for _ in 0..2048 {
            let count = (next() % 16 + 1) as u32;
            let block_size = [4u32, 512, 4096][(next() % 3) as usize];
            let mut bytes = sparse(0xcac3, 1, &[])[..28].to_vec();
            let mut expected_blocks = 0u32;
            for _ in 0..count {
                let kind = [0xcac1u16, 0xcac2, 0xcac3, 0xcac4][(next() % 4) as usize];
                let blocks = if kind == 0xcac4 { 0 } else { (next() % 8 + 1) as u32 };
                expected_blocks += blocks;
                let payload = match kind {
                    0xcac1 => blocks * block_size,
                    0xcac2 | 0xcac4 => 4,
                    _ => 0,
                };
                bytes.extend(kind.to_le_bytes());
                bytes.extend(0u16.to_le_bytes());
                bytes.extend(blocks.to_le_bytes());
                bytes.extend((12 + payload).to_le_bytes());
                bytes.resize(bytes.len() + payload as usize, 0x5a);
            }
            // A CRC-only image has zero output and is rejected by the header contract.
            if expected_blocks == 0 { continue; }
            bytes[12..16].copy_from_slice(&block_size.to_le_bytes());
            bytes[16..20].copy_from_slice(&expected_blocks.to_le_bytes());
            bytes[20..24].copy_from_slice(&count.to_le_bytes());
            let expected = u64::from(expected_blocks) * u64::from(block_size);
            assert_eq!(validate(bytes.clone(), expected).unwrap(), expected);
            assert!(validate(bytes.clone(), expected - 1).is_err());
            let mut damaged = bytes.clone();
            damaged.pop();
            assert!(validate(damaged, expected).is_err());
            bytes.push(0);
            assert!(validate(bytes, expected).is_err());
        }
    }
    fn sparse(kind: u16, count: u32, data: &[u8]) -> Vec<u8> {
        let mut v = Vec::new();
        v.extend(0xed26ff3au32.to_le_bytes());
        for n in [1u16, 0, 28, 12] {
            v.extend(n.to_le_bytes());
        }
        for n in [4096u32, count, 1, 0] {
            v.extend(n.to_le_bytes());
        }
        v.extend(kind.to_le_bytes());
        v.extend(0u16.to_le_bytes());
        v.extend(count.to_le_bytes());
        v.extend((12u32 + data.len() as u32).to_le_bytes());
        v.extend(data);
        v
    }
    fn validate(bytes: Vec<u8>, capacity: u64) -> Result<u64, String> {
        let mut cursor = Cursor::new(bytes);
        cursor.set_position(2);
        let result = validate_image_geometry(&mut cursor, capacity);
        assert_eq!(cursor.position(), 2);
        result
    }
    #[test]
    fn raw_bounds_and_empty_images() {
        assert_eq!(validate(vec![1, 2, 3], 3).unwrap(), 3);
        assert!(validate(vec![1; 32], 31).is_err());
        assert!(validate(vec![], 100).is_err());
    }
    #[test]
    fn compressed_size_cannot_authorize_expanded_overflow() {
        let bytes = sparse(0xcac3, 1024, &[]);
        assert!(
            validate(bytes.clone(), 4096)
                .unwrap_err()
                .contains("Expanded")
        );
        assert_eq!(validate(bytes, 4096 * 1024).unwrap(), 4096 * 1024);
    }
    #[test]
    fn accepts_raw_fill_and_header_extensions() {
        assert_eq!(
            validate(sparse(0xcac1, 1, &vec![0; 4096]), 4096).unwrap(),
            4096
        );
        let mut fill = sparse(0xcac2, 1, &[0; 4]);
        // Header extensions are opaque and do not alter payload accounting.
        fill[6..8].copy_from_slice(&9u16.to_le_bytes());
        fill[8..10].copy_from_slice(&32u16.to_le_bytes());
        fill.splice(28..28, [0; 4]);
        fill[10..12].copy_from_slice(&16u16.to_le_bytes());
        fill[40..44].copy_from_slice(&20u32.to_le_bytes());
        fill.splice(44..44, [0; 4]);
        assert_eq!(validate(fill, 4096).unwrap(), 4096);
    }
    #[test]
    fn crc_chunks_do_not_add_output_blocks() {
        let mut bytes = sparse(0xcac3, 1, &[]);
        bytes[20..24].copy_from_slice(&2u32.to_le_bytes());
        let crc = sparse(0xcac4, 0, &[0; 4]);
        bytes.extend_from_slice(&crc[28..]);
        assert_eq!(validate(bytes, 4096).unwrap(), 4096);
    }
    #[test]
    fn rejects_truncation_payload_mismatch_unknown_kind_and_trailing_data() {
        let mut truncated = sparse(0xcac1, 1, &vec![0; 4096]);
        truncated.pop();
        for bytes in [
            truncated,
            sparse(0xcac1, 1, &[0; 4]),
            sparse(0xbeef, 1, &[]),
            {
                let mut b = sparse(0xcac3, 1, &[]);
                b.push(0);
                b
            },
            {
                let mut b = sparse(0xcac3, 1, &[]);
                b[16..20].copy_from_slice(&2u32.to_le_bytes());
                b
            },
            {
                let mut b = sparse(0xcac3, 1, &[]);
                b[12..16].copy_from_slice(&3u32.to_le_bytes());
                b
            },
            {
                let mut b = sparse(0xcac3, 1, &[]);
                b[4..6].copy_from_slice(&2u16.to_le_bytes());
                b
            },
        ] {
            assert!(validate(bytes, u64::MAX).is_err());
        }
    }
}
