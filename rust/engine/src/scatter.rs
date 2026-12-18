//! Bounded scatter metadata parsing. Records never execute device commands.
pub const MAX_INPUT_BYTES: usize = 4 * 1024 * 1024;
pub const MAX_ENTRIES: usize = 4096;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ScatterEntry {
    pub partition: String,
    pub file_name: String,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum ScatterError {
    InputTooLarge,
    TooManyEntries,
}
impl std::fmt::Display for ScatterError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(match self {
            Self::InputTooLarge => "Scatter file is too large",
            Self::TooManyEntries => "Scatter has too many partitions",
        })
    }
}

/// Only explicit, enabled records with safe partition and image names are returned.
/// No image is inferred and no address, authentication or protection setting is used.
pub fn parse_scatter(input: &str) -> Result<Vec<ScatterEntry>, ScatterError> {
    if input.len() > MAX_INPUT_BYTES {
        return Err(ScatterError::InputTooLarge);
    }
    let mut entries = Vec::new();
    let mut partition = "";
    let mut file_name = "";
    let mut download = false;
    let mut in_record = false;
    for raw in input.lines() {
        let line = raw.trim().trim_start_matches('\u{feff}');
        if line.starts_with("- partition_index:") {
            flush(&mut entries, partition, file_name, download)?;
            partition = "";
            file_name = "";
            download = false;
            in_record = true;
        } else if in_record {
            if let Some(value) = line.strip_prefix("partition_name:") {
                partition = scalar(value);
            } else if let Some(value) = line.strip_prefix("file_name:") {
                file_name = scalar(value);
            } else if let Some(value) = line.strip_prefix("is_download:") {
                download = scalar(value).eq_ignore_ascii_case("true");
            }
        }
    }
    flush(&mut entries, partition, file_name, download)?;
    Ok(entries)
}

fn flush(
    entries: &mut Vec<ScatterEntry>,
    partition: &str,
    file_name: &str,
    download: bool,
) -> Result<(), ScatterError> {
    if download
        && safe_name(partition, 128)
        && safe_name(file_name, 255)
        && !file_name.eq_ignore_ascii_case("NONE")
    {
        if entries.len() == MAX_ENTRIES {
            return Err(ScatterError::TooManyEntries);
        }
        entries.push(ScatterEntry {
            partition: partition.to_owned(),
            file_name: file_name.to_owned(),
        });
    }
    Ok(())
}
fn safe_name(value: &str, limit: usize) -> bool {
    !value.is_empty()
        && value.len() <= limit
        && value != "."
        && value != ".."
        && value
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'.' | b'_' | b'-'))
}
fn scalar(value: &str) -> &str {
    let value = value.trim().split(" #").next().unwrap_or("").trim();
    let value = value
        .strip_prefix('"')
        .and_then(|v| v.strip_suffix('"'))
        .unwrap_or(value);
    value
        .strip_prefix('\'')
        .and_then(|v| v.strip_suffix('\''))
        .unwrap_or(value)
        .trim()
}

/// ASCII-only fields make tabs/newlines unambiguous without escaping or a JSON dependency.
pub fn encode_entries(entries: &[ScatterEntry]) -> Vec<u8> {
    let mut result = String::from("AMTXSCATTER\t1\n");
    for entry in entries {
        result.push_str(&entry.partition);
        result.push('\t');
        result.push_str(&entry.file_name);
        result.push('\n');
    }
    result.into_bytes()
}

#[cfg(test)]
mod tests {
    use super::*;
    fn record(partition: &str, file: &str, download: &str) -> String {
        format!(
            "- partition_index: SYS0\n  partition_name: {partition}\n  file_name: {file}\n  is_download: {download}\n"
        )
    }
    #[test]
    fn parses_indexed_records_quotes_comments_and_bom() {
        let input = "\u{feff}".to_owned()
            + &record("'boot_a'", "\"boot.img\" # selected", "TRUE")
            + &record("system", "system.img", "false")
            + &record("userdata", "none", "true");
        assert_eq!(
            parse_scatter(&input).unwrap(),
            vec![ScatterEntry {
                partition: "boot_a".into(),
                file_name: "boot.img".into()
            }]
        );
    }
    #[test]
    fn fields_outside_records_are_ignored_and_records_reset() {
        let input = "partition_name: boot\nfile_name: boot.img\nis_download: true\n".to_owned()
            + &record("system", "system.img", "true")
            + "- partition_index: SYS1\n  partition_name: vendor\n";
        let entries = parse_scatter(&input).unwrap();
        assert_eq!(entries.len(), 1);
        assert_eq!(entries[0].partition, "system");
    }
    #[test]
    fn duplicate_unsafe_field_clears_previous_value() {
        let input = record("boot", "boot.img", "true") + "  file_name: ../../unsafe.img\n";
        assert!(parse_scatter(&input).unwrap().is_empty());
    }
    #[test]
    fn rejects_unsafe_names_and_length_boundaries() {
        for bad in [
            "", ".", "..", "../boot", "a/b", "a\\b", "C:boot", "x y", "a;cmd", "a\0b", "%2e", "é",
        ] {
            assert!(
                parse_scatter(&record(bad, "boot.img", "true"))
                    .unwrap()
                    .is_empty(),
                "partition {bad:?}"
            );
            assert!(
                parse_scatter(&record("boot", bad, "true"))
                    .unwrap()
                    .is_empty(),
                "file {bad:?}"
            );
        }
        assert_eq!(
            parse_scatter(&record(&"p".repeat(128), &"f".repeat(255), "true"))
                .unwrap()
                .len(),
            1
        );
        assert!(
            parse_scatter(&record(&"p".repeat(129), "boot.img", "true"))
                .unwrap()
                .is_empty()
        );
        assert!(
            parse_scatter(&record("boot", &"f".repeat(256), "true"))
                .unwrap()
                .is_empty()
        );
    }
    #[test]
    fn bounds_input_and_output_without_partial_success() {
        assert!(
            parse_scatter(&"x".repeat(MAX_INPUT_BYTES))
                .unwrap()
                .is_empty()
        );
        assert_eq!(
            parse_scatter(&"x".repeat(MAX_INPUT_BYTES + 1)),
            Err(ScatterError::InputTooLarge)
        );
        let input: String = (0..MAX_ENTRIES)
            .map(|i| record(&format!("p{i}"), "boot.img", "true"))
            .collect();
        assert_eq!(parse_scatter(&input).unwrap().len(), MAX_ENTRIES);
        assert_eq!(
            parse_scatter(&(input + &record("extra", "boot.img", "true"))),
            Err(ScatterError::TooManyEntries)
        );
    }
    #[test]
    fn preserves_order_in_large_manifest_and_wire_output() {
        let input: String = (0..256)
            .map(|i| record(&format!("p{i}"), &format!("image{i}.img"), "true"))
            .collect();
        let entries = parse_scatter(&input).unwrap();
        for (i, entry) in entries.iter().enumerate() {
            assert_eq!(entry.partition, format!("p{i}"));
        }
        assert!(encode_entries(&entries).starts_with(b"AMTXSCATTER\t1\np0\timage0.img\n"));
        assert_eq!(encode_entries(&[]), b"AMTXSCATTER\t1\n");
    }
    #[test]
    fn malformed_input_matrix_never_emits_path_fields() {
        for i in 0..768 {
            let samples = [
                "",
                "- partition_index:",
                "\0",
                "file_name: ../boot.img",
                "- partition_index: SYS0\n is_download: maybe",
            ];
            let parsed = parse_scatter(samples[i % samples.len()]).unwrap();
            assert!(parsed.is_empty());
        }
    }
}
