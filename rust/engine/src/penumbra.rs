//! MediaTek DA operations shared by desktop and permission-gated external transports.
//! Uses upstream signing and automatic DA compatibility workflows unchanged.
use penumbra_mtk::{Device, DeviceBuilder, MtkPort, Partition, PartitionKind};
#[cfg(any(feature = "penumbra-desktop", feature = "penumbra-winusb"))]
use penumbra_mtk::{PortBackend, PortType};
use std::io::Write;
use std::path::{Path, PathBuf};
mod session;
pub use session::DaSession;

fn validate_partition_name(partition_name: &str) -> Result<(), String> {
    if partition_name.is_empty()
        || partition_name.len() > 128
        || !partition_name
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'_' || b == b'-' || b == b'.')
    {
        return Err("Invalid partition name".into());
    }
    Ok(())
}

fn validate_da(da_data: &[u8], auth_data: Option<&[u8]>) -> Result<(), String> {
    if da_data.is_empty() || da_data.len() > 64 * 1024 * 1024 {
        return Err("Download Agent must be between 1 byte and 64 MiB".into());
    }
    if auth_data.is_some_and(|data| data.is_empty() || data.len() > 16 * 1024 * 1024) {
        return Err("Authentication data must be between 1 byte and 16 MiB".into());
    }
    Ok(())
}

// Operations reconnect and fetch a fresh table, so the UI's earlier discovery
// validation cannot authorize geometry or disambiguate names for this connection.
fn resolve_partition(
    partitions: impl IntoIterator<Item = Partition>,
    name: &str,
) -> Result<Partition, String> {
    let mut target = None;
    for (index, partition) in partitions.into_iter().enumerate() {
        if index >= 4096 {
            return Err("Device returned more than 4096 partitions".into());
        }
        if partition.name == name {
            if target.is_some() {
                return Err(format!("Partition '{name}' is ambiguous on this device"));
            }
            target = Some(partition);
        }
    }
    let partition =
        target.ok_or_else(|| format!("Partition '{name}' is not present on this device"))?;
    if partition.size == 0
        || partition
            .address
            .checked_add(partition.size)
            .is_none_or(|end| end > i64::MAX as u64)
    {
        return Err(format!(
            "Partition '{name}' has invalid or unsupported geometry"
        ));
    }
    if matches!(
        partition.kind,
        PartitionKind::Unknown
            | PartitionKind::Ufs(penumbra_mtk::storage::UfsPartition::Unknown)
            | PartitionKind::Emmc(penumbra_mtk::storage::EmmcPartition::End)
    ) {
        return Err(format!("Partition '{name}' has an unknown storage section"));
    }
    Ok(partition)
}

#[derive(Clone, Copy)]
enum ConnectionStage {
    Handshake,
    DownloadAgent,
}

fn connection_error(stage: ConnectionStage, error: penumbra_mtk::Error) -> String {
    let prefix = match stage {
        ConnectionStage::Handshake => "MediaTek handshake failed",
        ConnectionStage::DownloadAgent => "Could not enter Download Agent mode",
    };
    if matches!(&error, penumbra_mtk::Error::Auth(penumbra_mtk::error::AuthError::NoSignerAvailable)) {
        let purpose = match stage {
            ConnectionStage::Handshake => "BROM/preloader SLA",
            ConnectionStage::DownloadAgent => "Download Agent SLA",
        };
        format!("{prefix}: {error}. {purpose} authentication requires a compatible authorized signing provider; no configured signer supports this challenge. The selected auth file does not supply an SLA signer. Built-in key coverage is limited. Upstream automatic DA compatibility handling is enabled; this error means it did not complete authentication. Use a compatible authorized signing provider for unsupported devices or Download Agents.")
    } else if matches!(&error, penumbra_mtk::Error::Protocol(penumbra_mtk::error::ProtocolError::PreloaderNeeded)) {
        format!("{prefix}: {error}. Select the device-compatible preloader file for EMI initialization, then reconnect in BROM/preloader mode.")
    } else {
        format!("{prefix}: {error}")
    }
}

fn connect_da<'a, P: MtkPort>(
    port: P,
    da_data: &'a [u8],
    auth_data: Option<&'a [u8]>,
) -> Result<Device<'a, P>, String> {
    connect_da_with_preloader(port, da_data, auth_data, None)
}

fn validate_preloader(preloader: Option<&[u8]>) -> Result<(), String> {
    use penumbra_mtk::hacc::TryRead;
    if let Some(data) = preloader {
        if data.is_empty() || data.len() > 64 * 1024 * 1024 {
            return Err("Preloader must be between 1 byte and 64 MiB".into());
        }
        penumbra_mtk::hacc::Preloader::try_read(data)
            .map_err(|error| format!("Invalid or unsupported preloader: {error}"))?;
    }
    Ok(())
}

fn connect_da_with_preloader<'a, P: MtkPort>(
    port: P,
    da_data: &'a [u8],
    auth_data: Option<&'a [u8]>,
    preloader: Option<&'a [u8]>,
) -> Result<Device<'a, P>, String> {
    validate_da(da_data, auth_data)?;
    validate_preloader(preloader)?;
    let mut builder = DeviceBuilder::new(port).with_da_data(da_data);
    if let Some(preloader) = preloader {
        builder = builder.with_preloader(preloader);
    }
    if let Some(auth) = auth_data {
        builder = builder.with_auth(auth);
    }
    let mut device = builder
        .build()
        .map_err(|error| format!("Invalid or unsupported Download Agent: {error}"))?;
    device
        .init()
        .map_err(|error| connection_error(ConnectionStage::Handshake, error))?;
    device
        .enter_da_mode()
        .map_err(|error| connection_error(ConnectionStage::DownloadAgent, error))?;
    Ok(device)
}

// Creates a new destination exclusively. The file is closed before incomplete output is
// removed, which is required on Windows. Existing destinations are never overwritten.
struct ReadbackFile {
    file: Option<std::fs::File>,
    path: PathBuf,
    committed: bool,
}

impl ReadbackFile {
    fn create(path: &Path) -> Result<Self, String> {
        let file = std::fs::OpenOptions::new()
            .write(true)
            .create_new(true)
            .open(path)
            .map_err(|e| format!("Could not create readback file (choose a new filename): {e}"))?;
        Ok(Self {
            file: Some(file),
            path: path.to_owned(),
            committed: false,
        })
    }
    fn finish(mut self, expected_size: u64) -> Result<(), String> {
        let file = self.file.as_mut().ok_or("Readback file is closed")?;
        file.flush()
            .map_err(|e| format!("Could not flush readback: {e}"))?;
        let actual = file
            .metadata()
            .map_err(|e| format!("Could not inspect readback: {e}"))?
            .len();
        if actual != expected_size {
            return Err(format!(
                "Incomplete readback: expected {expected_size} bytes, received {actual}"
            ));
        }
        file.sync_all()
            .map_err(|e| format!("Could not persist readback: {e}"))?;
        self.committed = true;
        Ok(())
    }
}

impl Drop for ReadbackFile {
    fn drop(&mut self) {
        drop(self.file.take());
        if !self.committed {
            let _ = std::fs::remove_file(&self.path);
        }
    }
}

// XML agents choose their own upload length. Enforce the requested partition
// size while writing, rather than discovering an oversized backup after transfer.
struct BoundedReadback<'a> {
    file: &'a mut std::fs::File,
    remaining: u64,
}

impl Write for BoundedReadback<'_> {
    fn write(&mut self, bytes: &[u8]) -> std::io::Result<usize> {
        if bytes.len() as u64 > self.remaining {
            return Err(std::io::Error::new(
                std::io::ErrorKind::InvalidData,
                "Readback exceeds the selected partition size",
            ));
        }
        let written = self.file.write(bytes)?;
        self.remaining -= written as u64;
        Ok(written)
    }

    fn flush(&mut self) -> std::io::Result<()> {
        self.file.flush()
    }
}

fn validate_write_target(
    partition_name: &str,
    image_size: u64,
    partition_size: u64,
) -> Result<(), String> {
    validate_partition_name(partition_name)?;
    if image_size == 0 {
        return Err("Image file is empty".into());
    }
    if image_size > partition_size {
        return Err(format!(
            "Image is {image_size} bytes, larger than the '{partition_name}' partition ({partition_size})"
        ));
    }
    Ok(())
}

#[cfg(any(feature = "penumbra-desktop", feature = "penumbra-winusb"))]
pub fn identify_first_mtk_device() -> Result<Vec<u8>, String> {
    let port = open_desktop_port()?;
    let mode = match port.connection_type() {
        penumbra_mtk::port::ConnectionType::Brom => "BROM",
        penumbra_mtk::port::ConnectionType::Preloader => "Preloader",
        penumbra_mtk::port::ConnectionType::Da => "Download Agent",
    };
    let mut device = DeviceBuilder::new(port)
        .build()
        .map_err(|error| format!("Could not initialize Penumbra device: {error}"))?;
    device
        .init()
        .map_err(|error| format!("MediaTek identification failed: {error}"))?;
    let info = device.devinfo().data();
    let mut result = format!(
        "AMTXMTK\t1\nmode\t{mode}\nhw_code\t{:04X}\nhw_subcode\t{:04X}\nhw_version\t{:04X}\nsw_version\t{:04X}\n",
        info.hw_code, info.hw_subcode, info.hw_ver, info.sw_ver,
    );
    result.push_str(&format!(
        "soc\t{}\n",
        info.chip
            .map(|chip| format!("{chip:?}"))
            .unwrap_or_else(|| "Unknown".into())
    ));
    Ok(result.into_bytes())
}

/// Uploads a user-selected Download Agent and returns its partition table.
/// Uses the same upstream automatic DA compatibility features as retained sessions.
fn list_partitions_using_port<P: MtkPort>(
    open_port: impl FnOnce() -> Result<P, String>,
    da_data: &[u8],
    auth_data: Option<&[u8]>,
) -> Result<Vec<u8>, String> {
    validate_da(da_data, auth_data)?;
    let mut device = connect_da(open_port()?, da_data, auth_data)?;
    list_partitions_connected(&mut device)
}

fn list_partitions_connected<P: MtkPort>(device: &mut Device<'_, P>) -> Result<Vec<u8>, String> {
    let partitions = device.partitions();
    if partitions.is_empty() {
        return Err("Download Agent connected but returned no partitions".into());
    }
    if partitions.len() > 4096 {
        return Err("Device returned more than 4096 partitions".into());
    }
    let mut output = String::from("AMTXPART\t1\n");
    for part in partitions {
        if part.name.is_empty()
            || part.name.len() > 128
            || !part
                .name
                .bytes()
                .all(|b| b.is_ascii_alphanumeric() || b == b'_' || b == b'-' || b == b'.')
        {
            continue;
        }
        output.push_str(&format!("{}\t{}\t{}\n", part.name, part.address, part.size));
        if output.len() > 512 * 1024 {
            return Err("Partition table exceeds 512 KiB".into());
        }
    }
    if output.lines().count() <= 1 {
        return Err("No partitions had valid names".into());
    }
    Ok(output.into_bytes())
}

/// Writes a bounded user image to one named partition using a user-selected DA.
fn write_partition_using_port<P: MtkPort, F>(
    open_port: impl FnOnce() -> Result<P, String>,
    da_data: &[u8],
    auth_data: Option<&[u8]>,
    partition_name: &str,
    image_path: &str,
    progress: F,
) -> Result<Vec<u8>, String>
where
    F: FnMut(u64, u64) + Send,
{
    validate_partition_name(partition_name)?;
    validate_da(da_data, auth_data)?;
    let mut image = std::fs::File::open(image_path)
        .map_err(|error| format!("Could not open image file: {error}"))?;
    let image_size = image
        .metadata()
        .map_err(|error| format!("Could not inspect image file: {error}"))?
        .len();
    let mut device = connect_da(open_port()?, da_data, auth_data)?;
    write_partition_connected(
        &mut device,
        partition_name,
        &mut image,
        image_size,
        progress,
    )
}

fn write_partition_connected<P: MtkPort, F: FnMut(u64, u64) + Send>(
    device: &mut Device<'_, P>,
    partition_name: &str,
    image: &mut std::fs::File,
    image_size: u64,
    mut progress: F,
) -> Result<Vec<u8>, String> {
    let partition = resolve_partition(device.partitions_iter(), partition_name)?;
    validate_write_target(partition_name, image_size, partition.size)?;
    crate::image_geometry::validate_image_geometry(image, partition.size)?;
    // Upstream also supports deliberately padded streams. A selected image file
    // must instead supply every declared byte, even if it changes after preflight.
    let mut source = ExactImageReader { inner: image, remaining: image_size };
    device
        .write_partition(partition_name, image_size, &mut source, &mut progress)
        .map_err(|error| format!("Penumbra partition write failed: {error}"))?;
    source.finish().map_err(|error| format!("Image changed during partition write: {error}"))?;
    Ok(format!("AMTXWRITE\t1\npartition\t{partition_name}\nbytes\t{image_size}\n").into_bytes())
}

struct ExactImageReader<R> {
    inner: R,
    remaining: u64,
}

impl<R: std::io::Read> std::io::Read for ExactImageReader<R> {
    fn read(&mut self, buffer: &mut [u8]) -> std::io::Result<usize> {
        if buffer.is_empty() || self.remaining == 0 {
            return Ok(0);
        }
        let requested = (buffer.len() as u64).min(self.remaining) as usize;
        let count = self.inner.read(&mut buffer[..requested])?;
        if count == 0 {
            return Err(std::io::Error::new(std::io::ErrorKind::UnexpectedEof, "Image ended before its declared size"));
        }
        self.remaining -= count as u64;
        Ok(count)
    }
}

impl<R: std::io::Read> ExactImageReader<R> {
    fn finish(&mut self) -> std::io::Result<()> {
        if self.remaining != 0 {
            return Err(std::io::Error::new(std::io::ErrorKind::UnexpectedEof, "Image was not fully transferred"));
        }
        let mut extra = [0u8; 1];
        loop {
            match self.inner.read(&mut extra) {
                Ok(0) => return Ok(()),
                Ok(_) => return Err(std::io::Error::new(std::io::ErrorKind::InvalidData, "Image grew beyond its declared size")),
                Err(error) if error.kind() == std::io::ErrorKind::Interrupted => continue,
                Err(error) => return Err(error),
            }
        }
    }
}

/// Reads the exact current-table partition into a new file, removing partial output on error.
fn read_partition_using_port<P: MtkPort, F>(
    open_port: impl FnOnce() -> Result<P, String>,
    da_data: &[u8],
    auth_data: Option<&[u8]>,
    partition_name: &str,
    output_path: &str,
    maximum_bytes: u64,
    progress: F,
) -> Result<Vec<u8>, String>
where
    F: FnMut(u64, u64) + Send,
{
    validate_partition_name(partition_name)?;
    validate_da(da_data, auth_data)?;
    if maximum_bytes == 0 || maximum_bytes > i64::MAX as u64 {
        return Err("Readback limit must be positive and fit the supported range".into());
    }
    let mut device = connect_da(open_port()?, da_data, auth_data)?;
    read_partition_connected(
        &mut device,
        partition_name,
        output_path,
        maximum_bytes,
        progress,
    )
}

fn read_partition_connected<P: MtkPort, F: FnMut(u64, u64) + Send>(
    device: &mut Device<'_, P>,
    partition_name: &str,
    output_path: &str,
    maximum_bytes: u64,
    mut progress: F,
) -> Result<Vec<u8>, String> {
    validate_partition_name(partition_name)?;
    let partition = resolve_partition(device.partitions_iter(), partition_name)?;
    validate_readback_capacity(partition.size, maximum_bytes)?;
    let mut output = ReadbackFile::create(Path::new(output_path))?;
    device
        .read_offset(
            partition.address,
            partition.size,
            partition.kind,
            BoundedReadback {
                file: output.file.as_mut().ok_or("Readback file is closed")?,
                remaining: partition.size,
            },
            &mut progress,
        )
        .map_err(|error| format!("Penumbra partition read failed: {error}"))?;
    output.finish(partition.size)?;
    Ok(format!(
        "AMTXREAD\t1\npartition\t{partition_name}\nbytes\t{}\n",
        partition.size
    )
    .into_bytes())
}

/// Raw full-partition erase using current GPT geometry. This is not a filesystem format.
fn erase_partition_using_port<P: MtkPort, F>(
    open_port: impl FnOnce() -> Result<P, String>,
    da_data: &[u8],
    auth_data: Option<&[u8]>,
    partition_name: &str,
    progress: F,
) -> Result<Vec<u8>, String>
where
    F: FnMut(u64, u64) + Send,
{
    validate_partition_name(partition_name)?;
    validate_da(da_data, auth_data)?;
    let mut device = connect_da(open_port()?, da_data, auth_data)?;
    erase_partition_connected(&mut device, partition_name, progress)
}

fn erase_partition_connected<P: MtkPort, F: FnMut(u64, u64) + Send>(
    device: &mut Device<'_, P>,
    partition_name: &str,
    mut progress: F,
) -> Result<Vec<u8>, String> {
    validate_partition_name(partition_name)?;
    let partition = resolve_partition(device.partitions_iter(), partition_name)?;
    device
        .erase_offset(
            partition.address,
            partition.size,
            partition.kind,
            &mut progress,
        )
        .map_err(|error| format!("Penumbra raw partition erase failed: {error}"))?;
    Ok(format!(
        "AMTXERASE\t1\npartition\t{partition_name}\nbytes\t{}\n",
        partition.size
    )
    .into_bytes())
}

fn validate_readback_capacity(partition_size: u64, maximum_bytes: u64) -> Result<(), String> {
    if maximum_bytes == 0 || maximum_bytes > i64::MAX as u64 || partition_size > maximum_bytes {
        return Err("Fresh partition size exceeds the preflight readback capacity".into());
    }
    Ok(())
}

#[cfg(any(feature = "penumbra-desktop", feature = "penumbra-winusb"))]
fn open_desktop_port() -> Result<PortType, String> {
    #[cfg(all(windows, feature = "penumbra-winusb"))]
    {
        // Official Antumbra can use existing COM/VCOM bindings when WinUSB
        // cannot claim the interface. Both are native Windows transports;
        // neither changes a driver or requires a libusb filter. Fallback ends
        // here: never reopen another backend after protocol/DA work begins.
        return desktop_discovery_result(windows_port_with_fallback(
            || PortType::find_and_open(None, None, PortBackend::Usb),
            || PortType::find_and_open(None, None, PortBackend::Serial),
        ));
    }
    #[cfg(not(all(windows, feature = "penumbra-winusb")))]
    {
        #[cfg(feature = "penumbra-winusb")]
        let backend = PortBackend::Usb;
        #[cfg(not(feature = "penumbra-winusb"))]
        let backend = PortBackend::Libusb;
        // Match Penumbra's default known-port discovery. A VID-only override accepts
        // normal MTP/ADB devices and nusb labels every override match Preloader,
        // including BROM 0e8d:0003. No overrides preserves the upstream mode table.
        desktop_discovery_result(PortType::find_and_open(None, None, backend))
    }
}

#[cfg(any(test, all(windows, feature = "penumbra-winusb")))]
fn windows_port_with_fallback<P, U: std::fmt::Display, S: std::fmt::Display>(
    usb: impl FnOnce() -> Result<Option<P>, U>,
    serial: impl FnOnce() -> Result<Option<P>, S>,
) -> Result<Option<P>, String> {
    let usb_error = match usb() {
        Ok(Some(port)) => return Ok(Some(port)),
        Ok(None) => None,
        Err(error) => Some(error.to_string()),
    };
    match serial() {
        Ok(Some(port)) => Ok(Some(port)),
        Ok(None) => match usb_error {
            Some(error) => Err(format!("WinUSB: {error}; native COM: no supported port")),
            None => Ok(None),
        },
        Err(error) => Err(format!(
            "WinUSB: {}; native COM: {error}",
            usb_error.as_deref().unwrap_or("no supported port"),
        )),
    }
}

#[cfg(any(feature = "penumbra-desktop", feature = "penumbra-winusb"))]
fn desktop_discovery_result<P, E: std::fmt::Display>(
    result: Result<Option<P>, E>,
) -> Result<P, String> {
    match result {
        Ok(Some(port)) => Ok(port),
        Ok(None) => Err("No supported MediaTek BROM or preloader USB port was found".to_owned()),
        // A restarted device may enumerate before its interface is openable.
        // Return to the cancellable UI polling loop with the original diagnostic.
        // DA upload/handshake errors occur later and are not retried here.
        Err(error) => Err(format!("MediaTek USB discovery pending: {error}")),
    }
}

#[cfg(any(feature = "penumbra-desktop", feature = "penumbra-winusb"))]
pub fn list_partitions_with_da(
    da_data: &[u8],
    auth_data: Option<&[u8]>,
) -> Result<Vec<u8>, String> {
    list_partitions_using_port(open_desktop_port, da_data, auth_data)
}

pub fn list_partitions_on_port<P: MtkPort>(
    port: P,
    da_data: &[u8],
    auth_data: Option<&[u8]>,
) -> Result<Vec<u8>, String> {
    list_partitions_using_port(|| Ok(port), da_data, auth_data)
}

#[cfg(any(feature = "penumbra-desktop", feature = "penumbra-winusb"))]
pub fn write_partition_with_da<F: FnMut(u64, u64) + Send>(
    da_data: &[u8],
    auth_data: Option<&[u8]>,
    partition_name: &str,
    image_path: &str,
    progress: F,
) -> Result<Vec<u8>, String> {
    write_partition_using_port(
        open_desktop_port,
        da_data,
        auth_data,
        partition_name,
        image_path,
        progress,
    )
}

pub fn write_partition_on_port<P: MtkPort, F: FnMut(u64, u64) + Send>(
    port: P,
    da_data: &[u8],
    auth_data: Option<&[u8]>,
    partition_name: &str,
    image_path: &str,
    progress: F,
) -> Result<Vec<u8>, String> {
    write_partition_using_port(
        || Ok(port),
        da_data,
        auth_data,
        partition_name,
        image_path,
        progress,
    )
}

#[cfg(any(feature = "penumbra-desktop", feature = "penumbra-winusb"))]
pub fn read_partition_with_da<F: FnMut(u64, u64) + Send>(
    da_data: &[u8],
    auth_data: Option<&[u8]>,
    partition_name: &str,
    output_path: &str,
    progress: F,
) -> Result<Vec<u8>, String> {
    read_partition_using_port(
        open_desktop_port,
        da_data,
        auth_data,
        partition_name,
        output_path,
        i64::MAX as u64,
        progress,
    )
}

/// Reads to a new file only if the fresh GPT size fits the caller's preflight capacity.
/// The bound is checked before creating output or issuing a partition read.
pub fn read_partition_on_port<P: MtkPort, F: FnMut(u64, u64) + Send>(
    port: P,
    da_data: &[u8],
    auth_data: Option<&[u8]>,
    partition_name: &str,
    output_path: &str,
    maximum_bytes: u64,
    progress: F,
) -> Result<Vec<u8>, String> {
    read_partition_using_port(
        || Ok(port),
        da_data,
        auth_data,
        partition_name,
        output_path,
        maximum_bytes,
        progress,
    )
}

#[cfg(any(feature = "penumbra-desktop", feature = "penumbra-winusb"))]
pub fn erase_partition_with_da<F: FnMut(u64, u64) + Send>(
    da_data: &[u8],
    auth_data: Option<&[u8]>,
    partition_name: &str,
    progress: F,
) -> Result<Vec<u8>, String> {
    erase_partition_using_port(
        open_desktop_port,
        da_data,
        auth_data,
        partition_name,
        progress,
    )
}

pub fn erase_partition_on_port<P: MtkPort, F: FnMut(u64, u64) + Send>(
    port: P,
    da_data: &[u8],
    auth_data: Option<&[u8]>,
    partition_name: &str,
    progress: F,
) -> Result<Vec<u8>, String> {
    erase_partition_using_port(|| Ok(port), da_data, auth_data, partition_name, progress)
}

#[cfg(test)]
mod tests {
    use super::{ReadbackFile, validate_write_target};
    use std::io::Write;

    #[test]
    fn selected_image_reader_rejects_short_sources_without_synthesizing_zeros() {
        use std::io::Read;
        for declared in [5, 8, u32::MAX as u64 + 1, i64::MAX as u64] {
            let mut reader = super::ExactImageReader { inner: &b"boot"[..], remaining: declared };
            let mut buffer = [0xa5; 16];
            assert_eq!(reader.read(&mut buffer).unwrap(), 4);
            assert_eq!(&buffer[..4], b"boot");
            assert_eq!(&buffer[4..], &[0xa5; 12]);
            assert_eq!(reader.read(&mut buffer).unwrap_err().kind(), std::io::ErrorKind::UnexpectedEof);
            assert_eq!(reader.finish().unwrap_err().kind(), std::io::ErrorKind::UnexpectedEof);
            assert_eq!(reader.remaining, declared - 4);
        }
    }

    #[test]
    fn selected_image_reader_requires_full_consumption_and_rejects_growth() {
        use std::io::Read;
        let mut reader = super::ExactImageReader { inner: &b"boot!"[..], remaining: 4 };
        assert_eq!(reader.read(&mut []).unwrap(), 0);
        assert_eq!(reader.finish().unwrap_err().kind(), std::io::ErrorKind::UnexpectedEof);
        let mut output = [0; 8];
        assert_eq!(reader.read(&mut output).unwrap(), 4);
        assert_eq!(&output[..4], b"boot");
        assert_eq!(reader.read(&mut output).unwrap(), 0);
        assert_eq!(reader.finish().unwrap_err().kind(), std::io::ErrorKind::InvalidData);
        let mut exact = super::ExactImageReader { inner: &b"boot"[..], remaining: 4 };
        exact.read_exact(&mut output[..4]).unwrap();
        exact.finish().unwrap();
    }

    #[test]
    fn selected_image_reader_final_probe_retries_interrupt_and_preserves_io_failure() {
        use std::io::{Error, ErrorKind, Read};
        struct Probe {
            responses: std::collections::VecDeque<std::io::Result<usize>>,
            calls: usize,
        }
        impl Read for Probe {
            fn read(&mut self, buffer: &mut [u8]) -> std::io::Result<usize> {
                assert_eq!(buffer.len(), 1, "finish must probe at most one extra byte");
                self.calls += 1;
                self.responses.pop_front().expect("unexpected extra final probe")
            }
        }
        let mut interrupted = super::ExactImageReader {
            inner: Probe {
                responses: [Err(ErrorKind::Interrupted.into()), Ok(0)].into(), calls: 0,
            },
            remaining: 0,
        };
        interrupted.finish().unwrap();
        assert_eq!(interrupted.inner.calls, 2);
        assert!(interrupted.inner.responses.is_empty());
        assert_eq!(interrupted.remaining, 0);

        let mut denied = super::ExactImageReader {
            inner: Probe {
                responses: [Err(Error::new(ErrorKind::PermissionDenied, "final probe permission revoked"))].into(), calls: 0,
            },
            remaining: 0,
        };
        let error = denied.finish().unwrap_err();
        assert_eq!(error.kind(), ErrorKind::PermissionDenied);
        assert_eq!(error.to_string(), "final probe permission revoked");
        assert_eq!(denied.inner.calls, 1);
        assert!(denied.inner.responses.is_empty());
        assert_eq!(denied.remaining, 0);
    }

    #[test]
    fn selected_image_reader_preserves_partial_reads_and_io_failures() {
        use std::io::{Read, Error, ErrorKind};
        struct Fragmented<'a> { data: &'a [u8], fragment: usize, interrupt: bool }
        impl Read for Fragmented<'_> {
            fn read(&mut self, buffer: &mut [u8]) -> std::io::Result<usize> {
                if self.interrupt { self.interrupt = false; return Err(ErrorKind::Interrupted.into()); }
                let size = buffer.len().min(self.fragment).min(self.data.len());
                buffer[..size].copy_from_slice(&self.data[..size]);
                self.data = &self.data[size..];
                Ok(size)
            }
        }
        for length in [1, 3, 4, 5, 16383, 16384, 16385, 32769] {
            let input: Vec<u8> = (0..length).map(|index| (index * 31 + 17) as u8).collect();
            for fragment in [1, 3, 127, 16384] {
                let mut reader = super::ExactImageReader {
                    inner: Fragmented { data: &input, fragment, interrupt: true }, remaining: length as u64,
                };
                let mut output = vec![0; length];
                reader.read_exact(&mut output).unwrap();
                reader.finish().unwrap();
                assert_eq!(output, input);
            }
        }
        struct Broken;
        impl Read for Broken {
            fn read(&mut self, _: &mut [u8]) -> std::io::Result<usize> { Err(Error::new(ErrorKind::PermissionDenied, "storage revoked")) }
        }
        let mut reader = super::ExactImageReader { inner: Broken, remaining: 4 };
        assert_eq!(reader.read(&mut [0; 4]).unwrap_err().kind(), ErrorKind::PermissionDenied);
        assert_eq!(reader.remaining, 4);
    }

    #[test]
    fn selected_image_reader_detects_real_file_truncation_after_first_chunk() {
        use std::io::Read;
        let path = std::env::temp_dir().join(format!("amtx-short-image-{}-{}", std::process::id(),
            std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap().as_nanos()));
        let mut file = std::fs::OpenOptions::new().read(true).write(true).create_new(true).open(&path).unwrap();
        file.write_all(&[0x71; 8192]).unwrap();
        use std::io::Seek;
        file.rewind().unwrap();
        {
            let mut source = super::ExactImageReader { inner: &mut file, remaining: 8192 };
            source.read_exact(&mut [0; 4096]).unwrap();
            source.inner.set_len(4096).unwrap();
            let mut next = [0xa5; 4096];
            assert_eq!(source.read(&mut next).unwrap_err().kind(), std::io::ErrorKind::UnexpectedEof);
            assert!(next.iter().all(|byte| *byte == 0xa5));
        }
        drop(file);
        std::fs::remove_file(path).unwrap();
    }


    #[test]
    fn upstream_signer_recognizes_supported_public_modulus_and_rejects_unknown_keys() {
        // Public RSA modulus from the unchanged upstream local-keyring fixture.
        // No private-key material is copied into this integration test.
        const MODULUS: &str = "db8f46cf8da80af8cca1aec9ff7b358cfe4cc5659ade5ef9c196905caaf979658349284723bef9524532b21f460c0897468be95d0aa92682144d1bfcb84afc7712ff3b5dc34153e5efe64b465a6d8cf2bd8c2fb1bf27d9c77f26e90baa3ddada18525d3f689441ef7b6dc5c4b8c496b0a9c92f29d26dac8ff8b137d6a93cf26ad391bf6124207ff9eb26e10b65269c6bad38eff0c50aab604a0128b874f24263037c605bc9f855252f78173141d166b632dbb549370af71efdc522532cb55c48b9a39a21ee8e0cc8bb34c394aec92155a16f95b646aa9e5f88c989eaf2d7f615bf5afe619e27dfab5adbbd7999db9590ab0f30c95c98da39616cad6494be52b7";
        let public: Vec<u8> = MODULUS.as_bytes().chunks_exact(2)
            .map(|pair| u8::from_str_radix(std::str::from_utf8(pair).unwrap(), 16).unwrap())
            .collect();
        let auth = penumbra_mtk::AuthManager::get();
        assert!(auth.can_sign(&public));
        let mut embedded = vec![0x19; 48];
        embedded.extend_from_slice(&public);
        embedded.extend_from_slice(&[0x27; 48]);
        assert!(auth.can_sign(&embedded));
        for purpose in [penumbra_mtk::SignPurpose::BromSla, penumbra_mtk::SignPurpose::DaSla] {
            let signature = auth.sign(&penumbra_mtk::SignRequest {
                purpose,
                pubk_mod: embedded.clone(),
                data: penumbra_mtk::SignData { raw: vec![0x31; 16], rnd: vec![0x47; 16], ..Default::default() },
            }).expect("upstream supported SLA signer must produce a signature");
            assert_eq!(signature.len(), public.len());
        }
        let unknown = vec![0xa5; public.len()];
        assert!(!auth.can_sign(&unknown));
        let request = penumbra_mtk::SignRequest {
            purpose: penumbra_mtk::SignPurpose::DaSla,
            pubk_mod: unknown,
            data: penumbra_mtk::SignData::default(),
        };
        assert!(matches!(auth.sign(&request), Err(penumbra_mtk::Error::Auth(
            penumbra_mtk::error::AuthError::NoSignerAvailable
        ))));
    }

    #[test]
    fn missing_signer_diagnostic_distinguishes_handshake_from_da_auth_and_preserves_cause() {
        for (stage, prefix, purpose) in [
            (super::ConnectionStage::Handshake, "MediaTek handshake failed:", "BROM/preloader SLA"),
            (super::ConnectionStage::DownloadAgent, "Could not enter Download Agent mode:", "Download Agent SLA"),
        ] {
            let message = super::connection_error(stage, penumbra_mtk::error::AuthError::NoSignerAvailable.into());
            assert!(message.starts_with(prefix));
            assert!(message.contains(purpose));
            assert!(message.contains("Auth Error: No signer is available for this operation"));
            assert!(message.contains("auth file does not supply an SLA signer"));
            assert!(message.contains("compatible authorized signing provider"));
        }
        let message = super::connection_error(super::ConnectionStage::DownloadAgent,
            penumbra_mtk::error::ConnectionError::PortNotOpen.into());
        assert!(message.starts_with("Could not enter Download Agent mode:"));
        assert!(!message.contains("signing provider"));
        let message = super::connection_error(super::ConnectionStage::DownloadAgent,
            penumbra_mtk::error::ProtocolError::PreloaderNeeded.into());
        assert!(message.contains("device-compatible preloader file for EMI"));
    }

    #[test]
    fn windows_discovery_keeps_winusb_first_and_does_not_open_serial_after_success() {
        assert_eq!(super::windows_port_with_fallback(
            || Ok::<_, &str>(Some(7)),
            || -> Result<Option<u8>, &str> { panic!("serial must not open after WinUSB success") },
        ), Ok(Some(7)));
    }

    #[test]
    fn windows_discovery_uses_native_serial_after_driver_or_enumeration_failure() {
        for error in ["incompatible driver is installed for this interface", "USB enumeration failed"] {
            assert_eq!(super::windows_port_with_fallback(
                || Err::<Option<u8>, _>(error),
                || Ok::<_, &str>(Some(9)),
            ), Ok(Some(9)));
        }
        assert_eq!(super::windows_port_with_fallback(
            || Ok::<Option<u8>, &str>(None),
            || Ok::<_, &str>(Some(9)),
        ), Ok(Some(9)));
    }

    #[test]
    fn windows_discovery_retains_both_backend_diagnostics_without_inventing_devices() {
        assert_eq!(super::windows_port_with_fallback(
            || Ok::<Option<u8>, &str>(None),
            || Ok::<Option<u8>, &str>(None),
        ), Ok(None));
        let error = super::windows_port_with_fallback(
            || Err::<Option<u8>, _>("incompatible driver"),
            || Err::<Option<u8>, _>("COM port busy"),
        ).unwrap_err();
        assert!(error.contains("WinUSB: incompatible driver"));
        assert!(error.contains("native COM: COM port busy"));
        assert!(super::windows_port_with_fallback(
            || Err::<Option<u8>, _>("incompatible driver"),
            || Ok::<Option<u8>, &str>(None),
        ).unwrap_err().contains("incompatible driver"));
        assert!(super::windows_port_with_fallback(
            || Ok::<Option<u8>, &str>(None),
            || Err::<Option<u8>, _>("COM port busy"),
        ).unwrap_err().contains("COM port busy"));
    }

    #[test]
    #[cfg(any(feature = "penumbra-desktop", feature = "penumbra-winusb"))]
    fn discovery_preserves_open_errors_for_retry_without_masking_success() {
        assert_eq!(super::desktop_discovery_result::<_, &str>(Ok(Some(7))), Ok(7));
        assert_eq!(super::desktop_discovery_result::<u8, &str>(Ok(None)).unwrap_err(),
            "No supported MediaTek BROM or preloader USB port was found");
        assert_eq!(super::desktop_discovery_result::<u8, _>(Err("interface busy")).unwrap_err(),
            "MediaTek USB discovery pending: interface busy");
    }

    #[test]
    fn readback_rejects_oversized_agent_output_before_it_reaches_disk() {
        let path = std::env::temp_dir().join(format!(
            "amtx-readback-bound-{}-{}",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
        let mut output = ReadbackFile::create(&path).unwrap();
        {
            let mut writer = super::BoundedReadback {
                file: output.file.as_mut().unwrap(),
                remaining: 8,
            };
            writer.write_all(b"part").unwrap();
            assert_eq!(
                writer.write_all(b"excess").unwrap_err().kind(),
                std::io::ErrorKind::InvalidData
            );
            assert_eq!(writer.remaining, 4);
            writer.write_all(b"done").unwrap();
            assert!(writer.write_all(b"!").is_err());
            assert_eq!(writer.write(&[]).unwrap(), 0);
        }
        assert_eq!(std::fs::read(&path).unwrap(), b"partdone");
        drop(output);
        assert!(!path.exists());
    }

    #[test]
    fn fresh_partition_lookup_rejects_ambiguous_or_invalid_geometry() {
        use penumbra_mtk::storage::{EmmcPartition, UfsPartition};
        use penumbra_mtk::{Partition, PartitionKind};
        let part = Partition::new(
            "boot_a",
            4096,
            8192,
            PartitionKind::Emmc(EmmcPartition::User),
        );
        let resolved = super::resolve_partition([part.clone()], "boot_a").unwrap();
        assert_eq!(resolved.address, 8192);
        assert_eq!(resolved.size, 4096);
        assert_eq!(resolved.kind, part.kind);
        assert!(super::resolve_partition([part.clone()], "boot").is_err());
        assert!(super::resolve_partition([part.clone()], "BOOT_A").is_err());
        assert!(super::resolve_partition([part.clone(), part.clone()], "boot_a").is_err());
        for (address, size) in [(0, 0), (u64::MAX, 1), (i64::MAX as u64, 1), (0, u64::MAX)] {
            let mut invalid = part.clone();
            invalid.address = address;
            invalid.size = size;
            assert!(super::resolve_partition([invalid], "boot_a").is_err());
        }
        for kind in [
            PartitionKind::Unknown,
            PartitionKind::Ufs(UfsPartition::Unknown),
            PartitionKind::Emmc(EmmcPartition::End),
        ] {
            let mut invalid = part.clone();
            invalid.kind = kind;
            assert!(super::resolve_partition([invalid], "boot_a").is_err());
        }
        let mut boundary = part.clone();
        boundary.address = i64::MAX as u64 - boundary.size;
        assert!(super::resolve_partition([boundary], "boot_a").is_ok());
        assert!(super::resolve_partition(std::iter::repeat_n(part, 4097), "missing").is_err());
    }

    #[test]
    fn write_target_validation_allows_boundary_and_rejects_unsafe_requests() {
        assert!(validate_write_target("boot_a", 4096, 4096).is_ok());
        assert!(validate_write_target("boot", 0, 4096).is_err());
        assert!(validate_write_target("boot", 4097, 4096).is_err());
        assert!(validate_write_target("../boot", 1, 4096).is_err());
        assert!(validate_write_target(&"a".repeat(129), 1, 4096).is_err());
    }
    #[test]
    fn readback_never_overwrites_and_cleans_partial_files() {
        let dir = std::env::temp_dir().join(format!(
            "amtx-readback-{}-{}",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
        std::fs::create_dir(&dir).unwrap();
        let path = dir.join("boot.img");
        {
            let mut output = ReadbackFile::create(&path).unwrap();
            output.file.as_mut().unwrap().write_all(b"partial").unwrap();
            assert!(ReadbackFile::create(&path).is_err());
        }
        assert!(!path.exists());
        let mut output = ReadbackFile::create(&path).unwrap();
        output
            .file
            .as_mut()
            .unwrap()
            .write_all(b"complete")
            .unwrap();
        output.finish(8).unwrap();
        assert!(ReadbackFile::create(&path).is_err());
        assert_eq!(std::fs::read(&path).unwrap(), b"complete");
        std::fs::remove_file(&path).unwrap();
        let mut output = ReadbackFile::create(&path).unwrap();
        output.file.as_mut().unwrap().write_all(b"short").unwrap();
        assert!(output.finish(100).is_err());
        assert!(!path.exists());
        std::fs::remove_dir(dir).unwrap();
    }
    #[test]
    fn fresh_readback_size_must_fit_preflight_capacity() {
        assert!(super::validate_readback_capacity(4096, 4096).is_ok());
        assert!(super::validate_readback_capacity(4095, 4096).is_ok());
        assert!(super::validate_readback_capacity(4097, 4096).is_err());
        assert!(super::validate_readback_capacity(4096, 0).is_err());
        assert!(super::validate_readback_capacity(4096, u64::MAX).is_err());
    }

    #[test]
    #[cfg(any(feature = "penumbra-desktop", feature = "penumbra-winusb"))]
    fn partition_operations_reject_invalid_names_before_opening_files_or_usb() {
        let invalid = [
            "",
            "../boot",
            "boot/a",
            "boot\nbytes\t1",
            "boot\0",
            "boot a",
        ];
        for name in invalid {
            assert_eq!(
                super::read_partition_using_port::<penumbra_mtk::port::PortType, _>(
                    || panic!("USB opened for invalid name"),
                    &[1],
                    None,
                    name,
                    "",
                    1,
                    |_, _| {}
                )
                .unwrap_err(),
                "Invalid partition name"
            );
            assert_eq!(
                super::erase_partition_using_port::<penumbra_mtk::port::PortType, _>(
                    || panic!("USB opened for invalid name"),
                    &[1],
                    None,
                    name,
                    |_, _| {}
                )
                .unwrap_err(),
                "Invalid partition name"
            );
            assert_eq!(
                super::write_partition_using_port::<penumbra_mtk::port::PortType, _>(
                    || panic!("USB opened for invalid name"),
                    &[1],
                    None,
                    name,
                    "",
                    |_, _| {}
                )
                .unwrap_err(),
                "Invalid partition name"
            );
        }
    }
}
