//! Native Windows COM handshake used by the explicit Force Fastboot action.
use jni::{JNIEnv, objects::{JByteArray, JObject}, sys::jbyteArray};
use serialport::{SerialPortType, available_ports};
use std::{io::{ErrorKind, Read, Write}, time::{Duration, Instant}};

const REQUEST: &[u8; 8] = b"FASTBOOT";
const CONFIRM: &[u8; 8] = b"READYTOO";
const DEADLINE: Duration = Duration::from_secs(90);
const PRELOADER_IDS: &[(u16, u16)] = &[
    (0x0E8D, 0x6000), (0x0E8D, 0x2000), (0x0E8D, 0x20FF),
    (0x0E8D, 0x3000), (0x22D9, 0x0006), (0x1004, 0x6000),
];

fn ensure_not_cancelled(env: &mut JNIEnv, cancelled: &JObject) -> Result<(), String> {
    if env.call_method(cancelled, "get", "()Z", &[]).and_then(|value| value.z()).map_err(|error| error.to_string())? {
        Err("Force Fastboot cancelled".into())
    } else {
        Ok(())
    }
}

fn enter_fastboot(env: &mut JNIEnv, cancelled: &JObject) -> Result<(), String> {
    let started = Instant::now();
    loop {
        ensure_not_cancelled(env, cancelled)?;
        if started.elapsed() >= DEADLINE {
            return Err("No MediaTek preloader answered READYTOO before the 90-second deadline".into());
        }
        let ports = available_ports().map_err(|error| format!("Could not enumerate native Windows COM ports: {error}"))?;
        let selected = ports.into_iter().find(|port| {
            matches!(&port.port_type, SerialPortType::UsbPort(info) if PRELOADER_IDS.contains(&(info.vid, info.pid)))
        });
        let Some(info) = selected else {
            std::thread::sleep(Duration::from_millis(100));
            continue;
        };
        let mut port = match serialport::new(&info.port_name, 115_200)
            .data_bits(serialport::DataBits::Eight)
            .parity(serialport::Parity::None)
            .stop_bits(serialport::StopBits::One)
            .flow_control(serialport::FlowControl::None)
            .timeout(Duration::from_millis(100))
            .open()
        {
            Ok(port) => port,
            Err(_) => {
                std::thread::sleep(Duration::from_millis(100));
                continue;
            }
        };
        while started.elapsed() < DEADLINE {
            ensure_not_cancelled(env, cancelled)?;
            port.write_all(REQUEST).map_err(|error| format!("Preloader COM write failed: {error}"))?;
            port.flush().map_err(|error| format!("Preloader COM flush failed: {error}"))?;
            let mut reply = [0u8; 8];
            let mut offset = 0;
            while offset < reply.len() && started.elapsed() < DEADLINE {
                ensure_not_cancelled(env, cancelled)?;
                match port.read(&mut reply[offset..]) {
                    Ok(0) => std::thread::sleep(Duration::from_millis(10)),
                    Ok(count) => offset += count,
                    Err(error) if matches!(error.kind(), ErrorKind::TimedOut | ErrorKind::WouldBlock) => {}
                    Err(error) => return Err(format!("Preloader COM read failed or device disconnected: {error}")),
                }
            }
            if offset == reply.len() && &reply == CONFIRM {
                return Ok(());
            }
        }
    }
    Err("Preloader did not answer READYTOO before the 90-second deadline".into())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_amtx_platform_NativeBindings_forceFastboot(
    mut env: JNIEnv, _this: JObject, cancelled: JObject,
) -> jbyteArray {
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| enter_fastboot(&mut env, &cancelled)));
    match result {
        Ok(Ok(())) => env.byte_array_from_slice(CONFIRM).map(|value| value.into_raw()).unwrap_or(std::ptr::null_mut()),
        Ok(Err(message)) => {
            if !env.exception_check().unwrap_or(true) { let _ = env.throw_new("java/lang/IllegalStateException", message); }
            std::ptr::null_mut()
        }
        Err(_) => {
            if !env.exception_check().unwrap_or(true) { let _ = env.throw_new("java/lang/IllegalStateException", "Native Force Fastboot operation failed"); }
            std::ptr::null_mut()
        }
    }
}
