//! Penumbra transport over an already-open, permission-gated Android USB Host connection.
//! Kotlin owns the connection and closes it in `use`, including when native code fails.
use jni::{
    JNIEnv, JavaVM,
    objects::{GlobalRef, JByteArray, JObject, JString, JValue},
    sys::{jbyteArray, jint, jlong},
};
use penumbra_mtk::{
    DeviceBuilder, MtkPort,
    error::{ConnectionError, Error, Result},
    port::{ConnectionType, MAX_TIMEOUT, MIN_TIMEOUT, PortLocation},
};
use std::{
    collections::VecDeque,
    io,
    panic::{AssertUnwindSafe, catch_unwind},
    time::{Duration, Instant},
};

const CHUNK: usize = 16 * 1024;
// Upstream da/protocol.rs keeps SPARSE_TIMEOUT private to its module.
const LOGICAL_TIMEOUT_LIMIT: Duration = Duration::from_secs(5 * 60);

fn validate_timeout(timeout: Duration) -> Result<()> {
    if timeout.is_zero() || timeout > LOGICAL_TIMEOUT_LIMIT {
        return Err(io_error(
            "USB logical timeout must be positive and at most 5 minutes",
        ));
    }
    Ok(())
}

// A sparse image can take several minutes to acknowledge. Android callbacks stay
// bounded to 10 seconds while reads poll until the original logical deadline.
fn poll_read(
    start: Instant,
    timeout: Duration,
    phase_deadline: Option<Instant>,
    mut attempt: impl FnMut(i32) -> Result<usize>,
) -> Result<usize> {
    let deadline = phase_deadline.map_or(start + timeout, |phase| phase.min(start + timeout));
    loop {
        let remaining = deadline
            .checked_duration_since(Instant::now())
            .ok_or(Error::Timeout)?;
        if remaining.is_zero() {
            return Err(Error::Timeout);
        }
        let timeout_ms = remaining.min(MAX_TIMEOUT).as_millis().max(1) as i32;
        let attempt_start = Instant::now();
        match attempt(timeout_ms) {
            Ok(0) | Err(Error::Timeout) => {
                // Disconnected devices and scripted transports may return immediately.
                // Avoid spinning while retaining the bounded overall deadline.
                if attempt_start.elapsed() < Duration::from_millis(1) {
                    std::thread::sleep(Duration::from_millis(1));
                }
            }
            result => return result,
        }
    }
}

fn read_request_size(remaining: usize, packet_size: usize) -> usize {
    remaining.min(CHUNK).div_ceil(packet_size) * packet_size
}

// Receiving only through the last required endpoint packet avoids waiting for
// a DA which will not send more data until the host acknowledges this frame.
fn read_buffered_exact(
    buf: &mut [u8],
    buffered: &mut VecDeque<u8>,
    packet_size: usize,
    mut receive: impl FnMut(&mut [u8]) -> Result<usize>,
) -> Result<usize> {
    let mut read = 0;
    while read < buf.len() {
        while read < buf.len() {
            let Some(byte) = buffered.pop_front() else {
                break;
            };
            buf[read] = byte;
            read += 1;
        }
        if read == buf.len() {
            break;
        }
        let mut chunk = vec![0u8; read_request_size(buf.len() - read, packet_size)];
        match receive(&mut chunk) {
            Ok(0) => continue,
            Ok(count) if count <= chunk.len() => buffered.extend(&chunk[..count]),
            result => {
                for byte in buf[..read].iter().rev() {
                    buffered.push_front(*byte);
                }
                return Err(match result {
                    Err(error) => error,
                    _ => io_error("Android USB returned an invalid transfer length"),
                });
            }
        }
    }
    Ok(read)
}

fn write_chunks(buf: &[u8], mut send: impl FnMut(&mut [u8]) -> Result<usize>) -> Result<()> {
    let mut written = 0;
    while written < buf.len() {
        let mut chunk = buf[written..buf.len().min(written + CHUNK)].to_vec();
        let count = send(&mut chunk)?;
        if count == 0 {
            return Err(Error::Timeout);
        }
        if count > chunk.len() {
            return Err(io_error("Android USB returned an invalid transfer length"));
        }
        written += count;
    }
    Ok(())
}

fn io_error(message: impl ToString) -> Error {
    Error::Io(io::Error::other(message.to_string()))
}

/// JNI references are global and JavaVM is thread safe; no JNIEnv crosses a thread boundary.
struct AndroidMtkPort {
    vm: JavaVM,
    transport: GlobalRef,
    mode: ConnectionType,
    timeout: Duration,
    buffered: VecDeque<u8>,
    read_packet_size: usize,
    open: bool,
    deadline: Option<Instant>,
}

impl AndroidMtkPort {
    fn new(env: &mut JNIEnv, transport: JObject, mode: jint) -> std::result::Result<Self, String> {
        let mode = match mode {
            0 => ConnectionType::Brom,
            1 => ConnectionType::Preloader,
            2 => ConnectionType::Da,
            _ => return Err("Invalid MediaTek USB mode".into()),
        };
        if transport.is_null() {
            return Err("Missing Android USB transport".into());
        }
        // Check the complete callback contract before any USB command is sent.
        let class = env
            .get_object_class(&transport)
            .map_err(|e| e.to_string())?;
        for (name, signature) in [
            ("getReadPacketSize", "()I"),
            ("readBulk", "([BI)I"),
            ("writeBulk", "([BI)I"),
            ("control", "(IIII[BI)I"),
        ] {
            env.get_method_id(&class, name, signature)
                .map_err(|e| e.to_string())?;
        }
        let result = env.call_method(&transport, "getReadPacketSize", "()I", &[]);
        let packet_size = callback_result(env, result).map_err(|e| e.to_string())?;
        if !matches!(packet_size, 8 | 16 | 32 | 64 | 512 | 1024) {
            return Err("Invalid Android USB bulk endpoint packet size".into());
        }
        Ok(Self {
            vm: env.get_java_vm().map_err(|e| e.to_string())?,
            transport: env.new_global_ref(transport).map_err(|e| e.to_string())?,
            mode,
            timeout: MIN_TIMEOUT,
            buffered: VecDeque::new(),
            read_packet_size: packet_size as usize,
            open: true,
            deadline: Some(Instant::now() + Duration::from_secs(90)),
        })
    }

    fn ensure_open(&self) -> Result<()> {
        if !self.open {
            return Err(ConnectionError::Closed.into());
        }
        if self
            .deadline
            .is_some_and(|deadline| Instant::now() >= deadline)
        {
            return Err(Error::Timeout);
        }
        Ok(())
    }

    fn remaining(start: Instant, timeout: Duration) -> Result<i32> {
        let remaining = timeout.checked_sub(start.elapsed()).ok_or(Error::Timeout)?;
        if remaining.is_zero() {
            return Err(Error::Timeout);
        }
        // Android's zero timeout means infinite, so always round up to at least one millisecond.
        Ok(remaining.min(MAX_TIMEOUT).as_millis().max(1) as i32)
    }

    fn transfer(&self, method: &str, buffer: &mut [u8], timeout_ms: i32) -> Result<usize> {
        self.ensure_open()?;
        let mut env = self.vm.attach_current_thread().map_err(io_error)?;
        let array = env.byte_array_from_slice(buffer).map_err(io_error)?;
        let array = env.auto_local(array);
        let result = env.call_method(
            self.transport.as_obj(),
            method,
            "([BI)I",
            &[JValue::Object(array.as_ref()), JValue::Int(timeout_ms)],
        );
        let count = callback_result(&mut env, result)?;
        if count < 0 {
            return Err(Error::Timeout);
        }
        if count as usize > buffer.len() {
            return Err(io_error("Android USB returned an invalid transfer length"));
        }
        if method == "readBulk" && count > 0 {
            let bytes = env.convert_byte_array(&*array).map_err(io_error)?;
            buffer[..count as usize].copy_from_slice(&bytes[..count as usize]);
        }
        Ok(count as usize)
    }

    fn control(
        &self,
        request_type: u8,
        request: u8,
        value: u16,
        index: u16,
        data: &mut [u8],
    ) -> Result<usize> {
        self.ensure_open()?;
        if data.len() > u16::MAX as usize {
            return Err(io_error("USB control transfer exceeds 65535 bytes"));
        }
        let mut env = self.vm.attach_current_thread().map_err(io_error)?;
        let array = env.auto_local(env.byte_array_from_slice(data).map_err(io_error)?);
        let result = env.call_method(
            self.transport.as_obj(),
            "control",
            "(IIII[BI)I",
            &[
                JValue::Int(request_type as i32),
                JValue::Int(request as i32),
                JValue::Int(value as i32),
                JValue::Int(index as i32),
                JValue::Object(array.as_ref()),
                JValue::Int(self.timeout.min(MAX_TIMEOUT).as_millis().max(1) as i32),
            ],
        );
        let count = callback_result(&mut env, result)?;
        if count < 0 {
            return Err(Error::Timeout);
        }
        if count as usize > data.len() {
            return Err(io_error("Android USB returned an invalid control length"));
        }
        if request_type & 0x80 != 0 && count > 0 {
            let bytes = env.convert_byte_array(&*array).map_err(io_error)?;
            data[..count as usize].copy_from_slice(&bytes[..count as usize]);
        }
        Ok(count as usize)
    }
}

// Clear callback exceptions before upstream retries: a pending exception would poison later JNI calls.
fn callback_result(
    env: &mut JNIEnv,
    result: jni::errors::Result<jni::objects::JValueOwned>,
) -> Result<i32> {
    match result {
        Ok(value) => value.i().map_err(io_error),
        Err(error) => {
            if env.exception_check().unwrap_or(true) {
                let _ = env.exception_clear();
            }
            Err(io_error(format!("Android USB callback failed: {error}")))
        }
    }
}

impl MtkPort for AndroidMtkPort {
    fn open(&mut self) -> Result<()> {
        self.ensure_open()
    }
    fn close(&mut self) -> Result<()> {
        self.open = false;
        self.buffered.clear();
        Ok(())
    }
    fn reenumerate(&mut self, _vid: u16, _pid: u16) -> Result<()> {
        Err(io_error(
            "USB reconnect requires a new Android permission-gated connection",
        ))
    }
    fn read_exact(&mut self, buf: &mut [u8]) -> Result<usize> {
        self.ensure_open()?;
        let mut last_progress = Instant::now();
        let mut buffered = std::mem::take(&mut self.buffered);
        let result = read_buffered_exact(buf, &mut buffered, self.read_packet_size, |chunk| {
            let result = poll_read(last_progress, self.timeout, self.deadline, |timeout| {
                self.transfer("readBulk", chunk, timeout)
            });
            if result.as_ref().is_ok_and(|count| *count > 0) {
                // Match upstream's transfer inactivity timeout: continued data
                // must not expire merely because a large frame takes >10s.
                last_progress = Instant::now();
            }
            result
        });
        self.buffered = buffered;
        result
    }

    fn write_all(&mut self, buf: &[u8]) -> Result<()> {
        self.ensure_open()?;
        write_chunks(buf, |chunk| {
            // Like upstream USB/serial, timeout applies to transfer inactivity,
            // not the aggregate duration of a progressing multi-chunk frame.
            self.transfer(
                "writeBulk",
                chunk,
                Self::remaining(Instant::now(), self.timeout)?,
            )
        })
    }

    fn flush(&mut self) -> Result<()> {
        self.ensure_open()
    }
    fn get_baudrate(&self) -> u32 {
        0
    }
    fn get_port_name(&self) -> String {
        "Android USB Host (permission granted)".into()
    }
    fn location(&self) -> Option<PortLocation> {
        None
    }
    fn set_timeout(&mut self, timeout: Duration) -> Result<()> {
        validate_timeout(timeout)?;
        self.timeout = timeout;
        Ok(())
    }
    fn get_timeout(&self) -> Duration {
        self.timeout
    }
    fn connection_type(&self) -> ConnectionType {
        self.mode
    }
    fn set_connection_type(&mut self, mode: ConnectionType) -> Result<()> {
        self.mode = mode;
        // DA entry completes before the potentially long partition transfer.
        if mode == ConnectionType::Da {
            self.deadline = None;
        }
        Ok(())
    }
    fn ctrl_out(
        &mut self,
        request_type: u8,
        request: u8,
        value: u16,
        index: u16,
        data: &[u8],
    ) -> Result<()> {
        if request_type & 0x80 != 0 {
            return Err(io_error("USB control OUT has IN direction"));
        }
        let count = self.control(request_type, request, value, index, &mut data.to_vec())?;
        if count != data.len() {
            return Err(io_error("Incomplete USB control OUT transfer"));
        }
        Ok(())
    }
    fn ctrl_in(
        &mut self,
        request_type: u8,
        request: u8,
        value: u16,
        index: u16,
        len: usize,
    ) -> Result<Vec<u8>> {
        if request_type & 0x80 == 0 || len > u16::MAX as usize {
            return Err(io_error("Invalid USB control IN request"));
        }
        let mut data = vec![0; len];
        let count = self.control(request_type, request, value, index, &mut data)?;
        data.truncate(count);
        Ok(data)
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_amtx_platform_NativeBindings_probeMtkUsb(
    mut env: JNIEnv,
    _this: JObject,
    transport: JObject,
    mode: jint,
) -> jbyteArray {
    let result = catch_unwind(AssertUnwindSafe(
        || -> std::result::Result<jbyteArray, String> {
            let port = AndroidMtkPort::new(&mut env, transport, mode)?;
            let mode_name = match port.mode {
                ConnectionType::Brom => "BROM",
                ConnectionType::Preloader => "Preloader",
                ConnectionType::Da => {
                    return Err("Connect in BROM or preloader mode for identification".into());
                }
            };
            let mut device = DeviceBuilder::new(port)
                .build()
                .map_err(|e| e.to_string())?;
            device
                .init()
                .map_err(|e| format!("MediaTek identification failed: {e}"))?;
            let info = device.devinfo().data();
            let soc = info
                .chip
                .map(|chip| format!("{chip:?}"))
                .unwrap_or_else(|| "Unknown".into());
            let response = format!(
                "AMTXMTK\t1\nmode\t{mode_name}\nhw_code\t{:04X}\nhw_subcode\t{:04X}\nhw_version\t{:04X}\nsw_version\t{:04X}\nsoc\t{soc}\n",
                info.hw_code, info.hw_subcode, info.hw_ver, info.sw_ver
            );
            Ok(env
                .byte_array_from_slice(response.as_bytes())
                .map_err(|e| e.to_string())?
                .into_raw())
        },
    ));
    match result {
        Ok(Ok(array)) => array,
        error => {
            if !env.exception_check().unwrap_or(true) {
                let message = match error {
                    Ok(Err(message)) => message,
                    _ => "Native Android MediaTek identification failed".into(),
                };
                let _ = env.throw_new("java/lang/IllegalStateException", message);
            }
            std::ptr::null_mut()
        }
    }
}

fn bounded_array(
    env: &mut JNIEnv,
    array: &JByteArray,
    maximum: usize,
    label: &str,
) -> std::result::Result<Vec<u8>, String> {
    let length = env.get_array_length(array).map_err(|e| e.to_string())?;
    if length <= 0 || length as usize > maximum {
        return Err(format!("{label} is empty or exceeds {maximum} bytes"));
    }
    env.convert_byte_array(array).map_err(|e| e.to_string())
}

fn bounded_string(
    env: &mut JNIEnv,
    value: &JString,
    maximum: usize,
    label: &str,
) -> std::result::Result<String, String> {
    let string = env.get_string(value).map_err(|e| e.to_string())?;
    let text = string.to_str().map_err(|e| e.to_string())?;
    if text.is_empty() || text.len() > maximum || text.contains('\0') {
        return Err(format!("Invalid {label}"));
    }
    Ok(text.to_owned())
}

fn android_result(
    env: &mut JNIEnv,
    result: std::thread::Result<std::result::Result<Vec<u8>, String>>,
) -> jbyteArray {
    let result = match result {
        Ok(result) => result,
        Err(_) => Err("Native Android MediaTek operation failed".into()),
    };
    let result = result.and_then(|bytes| {
        if bytes.len() > 512 * 1024 {
            return Err("Native MediaTek response exceeds 512 KiB".into());
        }
        env.byte_array_from_slice(&bytes)
            .map(|array| array.into_raw())
            .map_err(|e| e.to_string())
    });
    match result {
        Ok(array) => array,
        Err(message) => {
            if !env.exception_check().unwrap_or(true) {
                let _ = env.throw_new("java/lang/IllegalStateException", message);
            }
            std::ptr::null_mut()
        }
    }
}

fn da_arrays(
    env: &mut JNIEnv,
    da: &JByteArray,
    auth: &JByteArray,
) -> std::result::Result<(Vec<u8>, Option<Vec<u8>>), String> {
    let da = bounded_array(env, da, 64 * 1024 * 1024, "Download Agent")?;
    let auth = if auth.is_null() {
        None
    } else {
        Some(bounded_array(
            env,
            auth,
            16 * 1024 * 1024,
            "Authentication data",
        )?)
    };
    Ok((da, auth))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_amtx_platform_NativeBindings_listMtkPartitionsUsb(
    mut env: JNIEnv,
    _this: JObject,
    transport: JObject,
    mode: jint,
    da: JByteArray,
    auth: JByteArray,
) -> jbyteArray {
    let result = catch_unwind(AssertUnwindSafe(|| {
        let (da, auth) = da_arrays(&mut env, &da, &auth)?;
        let port = AndroidMtkPort::new(&mut env, transport, mode)?;
        if port.mode == ConnectionType::Da {
            return Err("Connect in BROM or preloader mode to upload a Download Agent".into());
        }
        amtx_engine::penumbra::list_partitions_on_port(port, &da, auth.as_deref())
    }));
    android_result(&mut env, result)
}

enum AndroidOperation {
    Write,
    Read(u64),
    Erase,
}

#[allow(clippy::too_many_arguments)]
fn partition_operation(
    mut env: JNIEnv,
    transport: JObject,
    mode: jint,
    da: JByteArray,
    auth: JByteArray,
    partition: JString,
    path: Option<JString>,
    listener: JObject,
    operation: AndroidOperation,
) -> jbyteArray {
    let result = catch_unwind(AssertUnwindSafe(|| {
        if matches!(operation, AndroidOperation::Read(0)) {
            return Err("Readback maximum must be positive".into());
        }
        let partition = bounded_string(&mut env, &partition, 128, "partition name")?;
        if !partition
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'_' || b == b'-' || b == b'.')
        {
            return Err("Invalid partition name".into());
        }
        let path = path
            .as_ref()
            .map(|value| bounded_string(&mut env, value, 32768, "image path"))
            .transpose()?;
        let (da, auth) = da_arrays(&mut env, &da, &auth)?;
        if listener.is_null() {
            return Err("Missing MediaTek progress listener".into());
        }
        let class = env.get_object_class(&listener).map_err(|e| e.to_string())?;
        env.get_method_id(&class, "onProgress", "(JJ)V")
            .map_err(|e| e.to_string())?;
        let listener = env.new_global_ref(listener).map_err(|e| e.to_string())?;
        let vm = env.get_java_vm().map_err(|e| e.to_string())?;
        let progress = move |completed: u64, total: u64| {
            if let Ok(mut env) = vm.attach_current_thread() {
                let _ = env.call_method(
                    listener.as_obj(),
                    "onProgress",
                    "(JJ)V",
                    &[
                        JValue::Long(completed.min(i64::MAX as u64) as i64),
                        JValue::Long(total.min(i64::MAX as u64) as i64),
                    ],
                );
                if env.exception_check().unwrap_or(true) {
                    let _ = env.exception_clear();
                }
            }
        };
        let port = AndroidMtkPort::new(&mut env, transport, mode)?;
        if port.mode == ConnectionType::Da {
            return Err("Connect in BROM or preloader mode to upload a Download Agent".into());
        }
        match operation {
            AndroidOperation::Write => amtx_engine::penumbra::write_partition_on_port(
                port,
                &da,
                auth.as_deref(),
                &partition,
                path.as_deref().ok_or("Missing image path")?,
                progress,
            ),
            AndroidOperation::Read(maximum) => amtx_engine::penumbra::read_partition_on_port(
                port,
                &da,
                auth.as_deref(),
                &partition,
                path.as_deref().ok_or("Missing readback path")?,
                maximum,
                progress,
            ),
            AndroidOperation::Erase => amtx_engine::penumbra::erase_partition_on_port(
                port,
                &da,
                auth.as_deref(),
                &partition,
                progress,
            ),
        }
    }));
    android_result(&mut env, result)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_amtx_platform_NativeBindings_flashMtkPartitionUsb(
    env: JNIEnv,
    _this: JObject,
    transport: JObject,
    mode: jint,
    da: JByteArray,
    auth: JByteArray,
    partition: JString,
    path: JString,
    listener: JObject,
) -> jbyteArray {
    partition_operation(
        env,
        transport,
        mode,
        da,
        auth,
        partition,
        Some(path),
        listener,
        AndroidOperation::Write,
    )
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_amtx_platform_NativeBindings_readMtkPartitionUsb(
    env: JNIEnv,
    _this: JObject,
    transport: JObject,
    mode: jint,
    da: JByteArray,
    auth: JByteArray,
    partition: JString,
    path: JString,
    maximum: jlong,
    listener: JObject,
) -> jbyteArray {
    partition_operation(
        env,
        transport,
        mode,
        da,
        auth,
        partition,
        Some(path),
        listener,
        AndroidOperation::Read(maximum.max(0) as u64),
    )
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_amtx_platform_NativeBindings_eraseMtkPartitionUsb(
    env: JNIEnv,
    _this: JObject,
    transport: JObject,
    mode: jint,
    da: JByteArray,
    auth: JByteArray,
    partition: JString,
    listener: JObject,
) -> jbyteArray {
    partition_operation(
        env,
        transport,
        mode,
        da,
        auth,
        partition,
        None,
        listener,
        AndroidOperation::Erase,
    )
}

#[cfg(test)]
mod timeout_tests {
    use super::*;

    #[test]
    fn partial_writes_preserve_bytes_and_failure_never_replays_data() {
        let original: Vec<u8> = (0..100_003).map(|n| n as u8).collect();
        let mut written = Vec::new();
        write_chunks(&original, |chunk| {
            assert!(chunk.len() <= CHUNK);
            let count = chunk.len().min(997);
            written.extend_from_slice(&chunk[..count]);
            Ok(count)
        })
        .unwrap();
        assert_eq!(written, original);
        let mut calls = 0;
        let failed = write_chunks(&original, |_| {
            calls += 1;
            Err(Error::Timeout)
        });
        assert!(matches!(failed, Err(Error::Timeout)));
        assert_eq!(calls, 1);
        assert!(matches!(
            write_chunks(&original, |_| Ok(0)),
            Err(Error::Timeout)
        ));
        assert!(write_chunks(&original, |chunk| Ok(chunk.len() + 1)).is_err());
    }

    #[test]
    fn packet_aligned_da_response_does_not_wait_past_ack_boundary() {
        for size in [512, 1024, 16384, 16385, 1024 * 1024] {
            let payload: Vec<u8> = (0..size).map(|n| n as u8).collect();
            let mut peer: VecDeque<u8> = payload.iter().copied().collect();
            let mut buffered = VecDeque::new();
            let mut output = vec![0; size];
            read_buffered_exact(&mut output, &mut buffered, 512, |request| {
                let available = peer.len().div_ceil(512) * 512;
                assert!(
                    request.len() <= available,
                    "request waits past DA ACK boundary"
                );
                let count = request.len().min(peer.len());
                for byte in &mut request[..count] {
                    *byte = peer.pop_front().unwrap();
                }
                Ok(count)
            })
            .unwrap();
            assert_eq!(output, payload);
            assert!(buffered.is_empty());
            assert!(peer.is_empty());
        }
    }

    #[test]
    fn coalesced_header_payload_and_timeout_keep_exact_byte_order() {
        let mut buffered = VecDeque::new();
        let original: Vec<u8> = (0..1024).map(|n| n as u8).collect();
        let mut first = [0u8; 12];
        read_buffered_exact(&mut first, &mut buffered, 512, |request| {
            request.copy_from_slice(&original[..512]);
            Ok(512)
        })
        .unwrap();
        assert_eq!(first, original[..12]);
        let mut body = vec![0; 1012];
        let failed = read_buffered_exact(&mut body, &mut buffered, 512, |_| Err(Error::Timeout));
        assert!(matches!(failed, Err(Error::Timeout)));
        assert_eq!(
            buffered.iter().copied().collect::<Vec<_>>(),
            original[12..512]
        );
        read_buffered_exact(&mut body, &mut buffered, 512, |request| {
            request.copy_from_slice(&original[512..]);
            Ok(512)
        })
        .unwrap();
        assert_eq!(body, original[12..]);
        assert!(buffered.is_empty());
    }

    #[test]
    fn receive_requests_stop_at_the_final_endpoint_packet() {
        for packet in [8usize, 16, 32, 64, 512, 1024] {
            for remaining in [
                1usize,
                12,
                64,
                511,
                512,
                513,
                1024,
                CHUNK,
                CHUNK + 1,
                1024 * 1024,
            ] {
                let requested = read_request_size(remaining, packet);
                assert!(requested <= CHUNK);
                assert_eq!(requested % packet, 0);
                assert!(requested >= remaining.min(CHUNK));
                assert!(requested < remaining.min(CHUNK) + packet);
            }
        }
        // A DA waiting for ACK after a full512-byte response must not face a
        //16KiB receive. A12-byte header still leaves space for a coalesced payload.
        assert_eq!(read_request_size(512, 512), 512);
        assert_eq!(read_request_size(1024, 512), 1024);
        assert_eq!(read_request_size(12, 512), 512);
    }

    #[test]
    fn sparse_logical_timeout_is_accepted_with_bounded_usb_callbacks() {
        assert!(validate_timeout(LOGICAL_TIMEOUT_LIMIT).is_ok());
        assert!(validate_timeout(Duration::ZERO).is_err());
        assert!(validate_timeout(LOGICAL_TIMEOUT_LIMIT + Duration::from_nanos(1)).is_err());
        let mut calls = 0;
        let count = poll_read(Instant::now(), LOGICAL_TIMEOUT_LIMIT, None, |timeout_ms| {
            assert!((1..=10_000).contains(&timeout_ms));
            calls += 1;
            if calls < 3 {
                Err(Error::Timeout)
            } else {
                Ok(7)
            }
        })
        .unwrap();
        assert_eq!(count, 7);
        assert_eq!(calls, 3);
        assert_eq!(
            AndroidMtkPort::remaining(Instant::now(), LOGICAL_TIMEOUT_LIMIT).unwrap(),
            10_000
        );
    }

    #[test]
    fn read_polling_stops_at_logical_or_handshake_deadline() {
        let mut calls = 0;
        let expired = Instant::now() - Duration::from_secs(1);
        assert!(matches!(
            poll_read(Instant::now(), LOGICAL_TIMEOUT_LIMIT, Some(expired), |_| {
                calls += 1;
                Ok(1)
            }),
            Err(Error::Timeout)
        ));
        assert_eq!(calls, 0);
        assert!(matches!(
            poll_read(Instant::now(), Duration::from_millis(5), None, |_| {
                calls += 1;
                Ok(0)
            }),
            Err(Error::Timeout)
        ));
        assert!(calls > 0);
    }

    #[test]
    fn read_polling_does_not_retry_transport_errors() {
        let mut calls = 0;
        assert!(matches!(
            poll_read(Instant::now(), LOGICAL_TIMEOUT_LIMIT, None, |_| {
                calls += 1;
                Err(io_error("disconnected"))
            }),
            Err(Error::Io(_))
        ));
        assert_eq!(calls, 1);
    }
}

pub(crate) fn create_da_session(
    env: &mut JNIEnv,
    transport: JObject,
    mode: jint,
    da: JByteArray,
    auth: JByteArray,
) -> std::result::Result<amtx_engine::penumbra::DaSession, String> {
    create_da_session_with_preloader(env, transport, mode, da, auth, JByteArray::default())
}

pub(crate) fn create_da_session_with_preloader(
    env: &mut JNIEnv,
    transport: JObject,
    mode: jint,
    da: JByteArray,
    auth: JByteArray,
    preloader: JByteArray,
) -> std::result::Result<amtx_engine::penumbra::DaSession, String> {
    let (da, auth) = da_arrays(env, &da, &auth)?;
    let preloader = if preloader.is_null() {
        None
    } else {
        let len = env
            .get_array_length(&preloader)
            .map_err(|e| e.to_string())?;
        if len <= 0 || len > 64 * 1024 * 1024 {
            return Err("Preloader must be between 1 byte and 64 MiB".into());
        }
        Some(
            env.convert_byte_array(&preloader)
                .map_err(|e| e.to_string())?,
        )
    };
    let port = AndroidMtkPort::new(env, transport, mode)?;
    amtx_engine::penumbra::DaSession::connect_on_port_with_preloader(port, da, auth, preloader)
}
