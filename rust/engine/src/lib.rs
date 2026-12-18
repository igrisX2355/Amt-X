//! Platform independent flashing domain; transport and protocol modules are added separately.
mod image_geometry;
#[cfg(any(
    feature = "penumbra-desktop",
    feature = "penumbra-winusb",
    feature = "penumbra-external"
))]
pub mod penumbra;
pub mod scatter;
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum EngineError {
    InvalidImage(String),
    UnsupportedOperation(String),
    Cancelled,
}
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PartitionImage {
    pub partition: String,
    pub path: String,
    pub size: u64,
}
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum JobState {
    Validating,
    WaitingForDevice,
    Transferring { sent: u64, total: u64 },
    Verifying,
    Complete,
    Failed(String),
    Cancelled,
}
pub fn validate_partition_name(name: &str) -> Result<(), EngineError> {
    if name.is_empty()
        || !name
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'_' || b == b'-')
    {
        return Err(EngineError::InvalidImage("invalid partition name".into()));
    }
    Ok(())
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn accepts_simple_partition_names() {
        assert!(validate_partition_name("boot_a").is_ok());
    }
    #[test]
    fn rejects_path_like_partition_names() {
        assert!(validate_partition_name("../boot").is_err());
    }
}
