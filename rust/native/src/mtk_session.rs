//! JNI handles refer to serialized DA workers; registry locks never span USB or callbacks.
use amtx_engine::penumbra::DaSession;
use jni::{
    JNIEnv,
    objects::{JByteArray, JObject, JString, JValue},
    sys::{jboolean, jbyteArray, jint, jlong},
};
use std::{
    collections::HashMap,
    panic::{AssertUnwindSafe, catch_unwind},
    sync::{
        Arc, Mutex, OnceLock,
        atomic::{AtomicI64, Ordering},
    },
};

static SESSIONS: OnceLock<Mutex<HashMap<jlong, Arc<DaSession>>>> = OnceLock::new();
static NEXT: AtomicI64 = AtomicI64::new(1);
fn registry() -> &'static Mutex<HashMap<jlong, Arc<DaSession>>> {
    SESSIONS.get_or_init(|| Mutex::new(HashMap::new()))
}
fn lookup(handle: jlong) -> Result<Arc<DaSession>, String> {
    registry()
        .lock()
        .map_err(|_| "DA session registry unavailable".to_owned())?
        .get(&handle)
        .cloned()
        .ok_or_else(|| "DA session is closed; reconnect the device".into())
}
fn insert(session: DaSession) -> Result<jlong, String> {
    let mut handle = NEXT.load(Ordering::Relaxed);
    loop {
        let next = handle
            .checked_add(1)
            .ok_or("DA session handle limit reached")?;
        match NEXT.compare_exchange_weak(handle, next, Ordering::Relaxed, Ordering::Relaxed) {
            Ok(_) => break,
            Err(current) => handle = current,
        }
    }
    let mut sessions = registry()
        .lock()
        .map_err(|_| "DA session registry unavailable".to_owned())?;
    if sessions.len() >= 16 {
        return Err("Too many open DA sessions; disconnect another session".into());
    }
    sessions.insert(handle, Arc::new(session));
    Ok(handle)
}
fn boundary<T: Default>(
    env: &mut JNIEnv,
    action: impl FnOnce(&mut JNIEnv) -> Result<T, String>,
) -> T {
    match catch_unwind(AssertUnwindSafe(|| action(env))) {
        Ok(Ok(value)) => value,
        failed => {
            if !env.exception_check().unwrap_or(true) {
                let message = match failed {
                    Ok(Err(message)) => message,
                    _ => "Native DA session failed".into(),
                };
                let _ = env.throw_new("java/lang/IllegalStateException", message);
            }
            T::default()
        }
    }
}
fn bytes(env: &mut JNIEnv, array: &JByteArray, maximum: usize) -> Result<Vec<u8>, String> {
    let len = env.get_array_length(array).map_err(|e| e.to_string())?;
    if len <= 0 || len as usize > maximum {
        return Err("DA/auth/preloader data is empty or exceeds the supported limit".into());
    }
    env.convert_byte_array(array).map_err(|e| e.to_string())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_amtx_platform_NativeBindings_connectMtkSessionWithPreloader(
    mut env: JNIEnv, _this: JObject, da: JByteArray, auth: JByteArray, preloader: JByteArray,
) -> jlong {
    boundary(&mut env, |env| {
        #[cfg(any(feature = "penumbra-desktop", feature = "penumbra-winusb"))]
        {
            let da = bytes(env, &da, 64 * 1024 * 1024)?;
            let auth = if auth.is_null() { None } else { Some(bytes(env, &auth, 16 * 1024 * 1024)?) };
            let preloader = if preloader.is_null() { None } else { Some(bytes(env, &preloader, 64 * 1024 * 1024)?) };
            insert(DaSession::connect_desktop_with_preloader(da, auth, preloader)?)
        }
        #[cfg(not(any(feature = "penumbra-desktop", feature = "penumbra-winusb")))]
        {
            let _ = (env, da, auth, preloader);
            Err("Desktop DA transport is unavailable".into())
        }
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_amtx_platform_NativeBindings_connectMtkUsbSessionWithPreloader(
    mut env: JNIEnv, _this: JObject, transport: JObject, mode: jint,
    da: JByteArray, auth: JByteArray, preloader: JByteArray,
) -> jlong {
    boundary(&mut env, |env| {
        #[cfg(feature = "penumbra-android")]
        {
            insert(crate::android_mtk::create_da_session_with_preloader(
                env, transport, mode, da, auth, preloader,
            )?)
        }
        #[cfg(not(feature = "penumbra-android"))]
        {
            let _ = (env, transport, mode, da, auth, preloader);
            Err("Android DA transport is unavailable".into())
        }
    })
}
fn string(env: &mut JNIEnv, value: JString, maximum: usize) -> Result<String, String> {
    if value.is_null()
        || env
            .call_method(&value, "length", "()I", &[])
            .and_then(|value| value.i())
            .map_err(|e| e.to_string())? as usize
            > maximum
    {
        return Err("Missing or oversized DA operation string".into());
    }
    let value = env
        .get_string(&value)
        .map_err(|e| e.to_string())?
        .to_str()
        .map_err(|e| e.to_string())?
        .to_owned();
    if value.is_empty() || value.len() > maximum || value.contains('\0') {
        return Err("Invalid DA operation string".into());
    }
    Ok(value)
}
fn progress(
    env: &mut JNIEnv,
    listener: JObject,
) -> Result<Box<dyn FnMut(u64, u64) + Send>, String> {
    if listener.is_null() {
        return Err("Missing progress listener".into());
    }
    let class = env.get_object_class(&listener).map_err(|e| e.to_string())?;
    env.get_method_id(class, "onProgress", "(JJ)V")
        .map_err(|e| e.to_string())?;
    let vm = env.get_java_vm().map_err(|e| e.to_string())?;
    let listener = env.new_global_ref(listener).map_err(|e| e.to_string())?;
    Ok(Box::new(move |done, total| {
        if let Ok(mut env) = vm.attach_current_thread() {
            let _ = env.call_method(
                listener.as_obj(),
                "onProgress",
                "(JJ)V",
                &[JValue::Long(done as i64), JValue::Long(total as i64)],
            );
            if env.exception_check().unwrap_or(false) {
                let _ = env.exception_clear();
            }
        }
    }))
}
fn output(env: &mut JNIEnv, result: Result<Vec<u8>, String>) -> Result<jbyteArray, String> {
    env.byte_array_from_slice(&result?)
        .map(|a| a.into_raw())
        .map_err(|e| e.to_string())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_amtx_platform_NativeBindings_connectMtkSession(
    mut env: JNIEnv,
    _this: JObject,
    da: JByteArray,
    auth: JByteArray,
) -> jlong {
    boundary(&mut env, |env| {
        #[cfg(any(feature = "penumbra-desktop", feature = "penumbra-winusb"))]
        {
            let da = bytes(env, &da, 64 * 1024 * 1024)?;
            let auth = if auth.is_null() {
                None
            } else {
                Some(bytes(env, &auth, 16 * 1024 * 1024)?)
            };
            insert(DaSession::connect_desktop(da, auth)?)
        }
        #[cfg(not(any(feature = "penumbra-desktop", feature = "penumbra-winusb")))]
        {
            let _ = (env, da, auth);
            Err("Desktop DA transport is unavailable".into())
        }
    })
}
#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_amtx_platform_NativeBindings_connectMtkUsbSession(
    mut env: JNIEnv,
    _this: JObject,
    transport: JObject,
    mode: jint,
    da: JByteArray,
    auth: JByteArray,
) -> jlong {
    boundary(&mut env, |env| {
        #[cfg(feature = "penumbra-android")]
        {
            insert(crate::android_mtk::create_da_session(
                env, transport, mode, da, auth,
            )?)
        }
        #[cfg(not(feature = "penumbra-android"))]
        {
            let _ = (env, transport, mode, da, auth);
            Err("Android DA transport is unavailable".into())
        }
    })
}
#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_amtx_platform_NativeBindings_listMtkSessionPartitions(
    mut env: JNIEnv,
    _this: JObject,
    handle: jlong,
) -> jbyteArray {
    boundary(&mut env, |env| {
        let session = lookup(handle)?;
        output(env, session.list_partitions())
    })
}
#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_amtx_platform_NativeBindings_flashMtkSessionPartition(
    mut env: JNIEnv,
    _this: JObject,
    handle: jlong,
    partition: JString,
    path: JString,
    listener: JObject,
) -> jbyteArray {
    boundary(&mut env, |env| {
        let session = lookup(handle)?;
        let partition = string(env, partition, 128)?;
        let path = string(env, path, 32768)?;
        let listener = progress(env, listener)?;
        output(env, session.write_partition(partition, path, listener))
    })
}
#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_amtx_platform_NativeBindings_readMtkSessionPartition(
    mut env: JNIEnv,
    _this: JObject,
    handle: jlong,
    partition: JString,
    path: JString,
    maximum: jlong,
    listener: JObject,
) -> jbyteArray {
    boundary(&mut env, |env| {
        let session = lookup(handle)?;
        if maximum <= 0 {
            return Err("Invalid readback capacity".into());
        }
        let partition = string(env, partition, 128)?;
        let path = string(env, path, 32768)?;
        let listener = progress(env, listener)?;
        output(
            env,
            session.read_partition(partition, path, maximum as u64, listener),
        )
    })
}
#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_amtx_platform_NativeBindings_eraseMtkSessionPartition(
    mut env: JNIEnv,
    _this: JObject,
    handle: jlong,
    partition: JString,
    listener: JObject,
) -> jbyteArray {
    boundary(&mut env, |env| {
        let session = lookup(handle)?;
        let partition = string(env, partition, 128)?;
        let listener = progress(env, listener)?;
        output(env, session.erase_partition(partition, listener))
    })
}
#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_amtx_platform_NativeBindings_closeMtkSession(
    mut env: JNIEnv,
    _this: JObject,
    handle: jlong,
) {
    boundary(&mut env, |_| {
        let session = registry()
            .lock()
            .map_err(|_| "DA session registry unavailable".to_owned())?
            .remove(&handle);
        if let Some(session) = session {
            session.close()?;
        }
        Ok(())
    })
}
#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_amtx_platform_NativeBindings_isMtkSessionOpen(
    mut env: JNIEnv,
    _this: JObject,
    handle: jlong,
) -> jboolean {
    boundary(&mut env, |_| {
        Ok(lookup(handle)
            .map(|session| session.is_open())
            .unwrap_or(false) as jboolean)
    })
}
