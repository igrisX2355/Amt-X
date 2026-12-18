#[cfg(feature = "penumbra-android")]
mod android_mtk;
#[cfg(windows)]
mod force_fastboot;
#[cfg(any(
    feature = "penumbra-desktop",
    feature = "penumbra-winusb",
    feature = "penumbra-android"
))]
mod mtk_session;
// Small JNI boundary. Data is copied, bounded and validated.
use amtx_engine::scatter::{MAX_INPUT_BYTES, encode_entries, parse_scatter};
#[cfg(any(feature = "penumbra-desktop", feature = "penumbra-winusb"))]
use jni::objects::{GlobalRef, JValue};
use jni::{
    JNIEnv,
    objects::{JByteArray, JObject, JString},
    sys::{jbyteArray, jint},
};
use std::panic::{AssertUnwindSafe, catch_unwind};

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_amtx_platform_NativeBindings_apiVersion(
    _env: JNIEnv,
    _this: JObject,
) -> jint {
    1
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_amtx_platform_NativeBindings_parseScatter(
    mut env: JNIEnv,
    _this: JObject,
    input: JByteArray,
) -> jbyteArray {
    let result = catch_unwind(AssertUnwindSafe(|| -> Result<jbyteArray, String> {
        let length = env.get_array_length(&input).map_err(|e| e.to_string())?;
        if length < 0 || length as usize > MAX_INPUT_BYTES {
            return Err("Scatter file is too large".into());
        }
        let bytes = env.convert_byte_array(&input).map_err(|e| e.to_string())?;
        let text = std::str::from_utf8(&bytes)
            .map_err(|_| "Scatter file is not valid UTF-8".to_owned())?;
        let entries = parse_scatter(text).map_err(|e| e.to_string())?;
        let output = encode_entries(&entries);
        Ok(env
            .byte_array_from_slice(&output)
            .map_err(|e| e.to_string())?
            .into_raw())
    }));
    match result {
        Ok(Ok(array)) => array,
        failure => {
            if !env.exception_check().unwrap_or(true) {
                let (kind, message) = match failure {
                    Ok(Err(message)) => ("java/lang/IllegalArgumentException", message),
                    _ => (
                        "java/lang/IllegalStateException",
                        "Native engine failed while reading scatter metadata".into(),
                    ),
                };
                let _ = env.throw_new(kind, message);
            }
            std::ptr::null_mut()
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_amtx_platform_NativeBindings_probeMtk(
    mut env: JNIEnv,
    _this: JObject,
) -> jbyteArray {
    let result = catch_unwind(AssertUnwindSafe(|| -> Result<jbyteArray, String> {
        #[cfg(any(feature = "penumbra-desktop", feature = "penumbra-winusb"))]
        {
            let bytes = amtx_engine::penumbra::identify_first_mtk_device()?;
            if bytes.len() > 16 * 1024 {
                return Err("Penumbra identification response exceeds its limit".into());
            }
            Ok(env
                .byte_array_from_slice(&bytes)
                .map_err(|error| error.to_string())?
                .into_raw())
        }
        #[cfg(not(any(feature = "penumbra-desktop", feature = "penumbra-winusb")))]
        {
            Err("Penumbra USB transport is not available on this platform build".into())
        }
    }));
    match result {
        Ok(Ok(array)) => array,
        failure => {
            if !env.exception_check().unwrap_or(true) {
                let message = match failure {
                    Ok(Err(message)) => message,
                    _ => "Native Penumbra identification failed".into(),
                };
                let _ = env.throw_new("java/lang/IllegalStateException", message);
            }
            std::ptr::null_mut()
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_amtx_platform_NativeBindings_listMtkPartitions(
    mut env: JNIEnv,
    _this: JObject,
    da_array: JByteArray,
    auth_array: JByteArray,
) -> jbyteArray {
    let result = catch_unwind(AssertUnwindSafe(|| -> Result<jbyteArray, String> {
        #[cfg(any(feature = "penumbra-desktop", feature = "penumbra-winusb"))]
        {
            let da_len = env.get_array_length(&da_array).map_err(|e| e.to_string())?;
            if da_len <= 0 || da_len as usize > 64 * 1024 * 1024 {
                return Err("Download Agent must be between 1 byte and 64 MiB".into());
            }
            let da = env
                .convert_byte_array(&da_array)
                .map_err(|e| e.to_string())?;
            let auth = if auth_array.is_null() {
                None
            } else {
                let len = env
                    .get_array_length(&auth_array)
                    .map_err(|e| e.to_string())?;
                if len <= 0 || len as usize > 16 * 1024 * 1024 {
                    return Err("Authentication data must be between 1 byte and 16 MiB".into());
                }
                Some(
                    env.convert_byte_array(&auth_array)
                        .map_err(|e| e.to_string())?,
                )
            };
            let bytes = amtx_engine::penumbra::list_partitions_with_da(&da, auth.as_deref())?;
            Ok(env
                .byte_array_from_slice(&bytes)
                .map_err(|e| e.to_string())?
                .into_raw())
        }
        #[cfg(not(any(feature = "penumbra-desktop", feature = "penumbra-winusb")))]
        {
            let _ = (da_array, auth_array);
            Err("Penumbra USB transport is not available on this platform build".into())
        }
    }));
    match result {
        Ok(Ok(array)) => array,
        failure => {
            if !env.exception_check().unwrap_or(true) {
                let message = match failure {
                    Ok(Err(message)) => message,
                    _ => "Native Penumbra partition discovery failed".into(),
                };
                let _ = env.throw_new("java/lang/IllegalStateException", message);
            }
            std::ptr::null_mut()
        }
    }
}

#[derive(Clone, Copy)]
enum MtkPartitionOperation {
    Write,
    Read,
    RawErase,
}

fn mtk_partition_operation(
    mut env: JNIEnv,
    da_array: JByteArray,
    auth_array: JByteArray,
    partition: JString,
    file_path: Option<JString>,
    listener: JObject,
    operation: MtkPartitionOperation,
) -> jbyteArray {
    let result = catch_unwind(AssertUnwindSafe(|| -> Result<jbyteArray, String> {
        #[cfg(any(feature = "penumbra-desktop", feature = "penumbra-winusb"))]
        {
            let da_len = env
                .get_array_length(&da_array)
                .map_err(|error| error.to_string())?;
            if da_len <= 0 || da_len as usize > 64 * 1024 * 1024 {
                return Err("Download Agent must be between 1 byte and 64 MiB".into());
            }
            let da = env
                .convert_byte_array(&da_array)
                .map_err(|error| error.to_string())?;
            let auth = if auth_array.is_null() {
                None
            } else {
                let len = env
                    .get_array_length(&auth_array)
                    .map_err(|error| error.to_string())?;
                if len <= 0 || len as usize > 16 * 1024 * 1024 {
                    return Err("Authentication data must be between 1 byte and 16 MiB".into());
                }
                Some(
                    env.convert_byte_array(&auth_array)
                        .map_err(|error| error.to_string())?,
                )
            };
            let partition_name = env
                .get_string(&partition)
                .map_err(|error| error.to_string())?
                .to_str()
                .map_err(|error| error.to_string())?
                .to_owned();
            let file_path = file_path
                .as_ref()
                .map(|path| -> Result<String, String> {
                    Ok(env
                        .get_string(path)
                        .map_err(|error| error.to_string())?
                        .to_str()
                        .map_err(|error| error.to_string())?
                        .to_owned())
                })
                .transpose()?;
            let vm = env.get_java_vm().map_err(|error| error.to_string())?;
            let listener: GlobalRef = env
                .new_global_ref(listener)
                .map_err(|error| error.to_string())?;
            let progress = move |completed: u64, total: u64| {
                if let Ok(mut callback_env) = vm.attach_current_thread() {
                    let _ = callback_env.call_method(
                        listener.as_obj(),
                        "onProgress",
                        "(JJ)V",
                        &[JValue::Long(completed as i64), JValue::Long(total as i64)],
                    );
                    if callback_env.exception_check().unwrap_or(false) {
                        let _ = callback_env.exception_clear();
                    }
                }
            };
            let bytes = match operation {
                MtkPartitionOperation::Write => amtx_engine::penumbra::write_partition_with_da(
                    &da,
                    auth.as_deref(),
                    &partition_name,
                    file_path.as_deref().ok_or("Missing image path")?,
                    progress,
                ),
                MtkPartitionOperation::Read => amtx_engine::penumbra::read_partition_with_da(
                    &da,
                    auth.as_deref(),
                    &partition_name,
                    file_path.as_deref().ok_or("Missing output path")?,
                    progress,
                ),
                MtkPartitionOperation::RawErase => amtx_engine::penumbra::erase_partition_with_da(
                    &da,
                    auth.as_deref(),
                    &partition_name,
                    progress,
                ),
            }?;
            Ok(env
                .byte_array_from_slice(&bytes)
                .map_err(|error| error.to_string())?
                .into_raw())
        }
        #[cfg(not(any(feature = "penumbra-desktop", feature = "penumbra-winusb")))]
        {
            let _ = (
                da_array, auth_array, partition, file_path, listener, operation,
            );
            Err("Penumbra USB transport is not available on this platform build".into())
        }
    }));
    match result {
        Ok(Ok(array)) => array,
        failure => {
            if !env.exception_check().unwrap_or(true) {
                let message = match failure {
                    Ok(Err(message)) => message,
                    _ => "Native Penumbra partition operation failed".into(),
                };
                let _ = env.throw_new("java/lang/IllegalStateException", message);
            }
            std::ptr::null_mut()
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_amtx_platform_NativeBindings_flashMtkPartition(
    env: JNIEnv,
    _this: JObject,
    da: JByteArray,
    auth: JByteArray,
    partition: JString,
    image_path: JString,
    listener: JObject,
) -> jbyteArray {
    mtk_partition_operation(
        env,
        da,
        auth,
        partition,
        Some(image_path),
        listener,
        MtkPartitionOperation::Write,
    )
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_amtx_platform_NativeBindings_readMtkPartition(
    env: JNIEnv,
    _this: JObject,
    da: JByteArray,
    auth: JByteArray,
    partition: JString,
    output_path: JString,
    listener: JObject,
) -> jbyteArray {
    mtk_partition_operation(
        env,
        da,
        auth,
        partition,
        Some(output_path),
        listener,
        MtkPartitionOperation::Read,
    )
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_amtx_platform_NativeBindings_eraseMtkPartition(
    env: JNIEnv,
    _this: JObject,
    da: JByteArray,
    auth: JByteArray,
    partition: JString,
    listener: JObject,
) -> jbyteArray {
    mtk_partition_operation(
        env,
        da,
        auth,
        partition,
        None,
        listener,
        MtkPartitionOperation::RawErase,
    )
}
