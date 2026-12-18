//! A serialized DA worker owns both the borrowed DA bytes and the live protocol.
use super::*;
use std::sync::{
    Arc, Mutex,
    atomic::{AtomicBool, Ordering},
    mpsc,
};

type Progress = Box<dyn FnMut(u64, u64) + Send>;
type Reply = Result<Vec<u8>, String>;
struct WorkerState(Arc<AtomicBool>);
impl Drop for WorkerState {
    fn drop(&mut self) {
        self.0.store(false, Ordering::Release);
    }
}
enum Command {
    List,
    Write(String, String, Progress),
    Read(String, String, u64, Progress),
    Erase(String, Progress),
    Close,
}
impl Command {
    fn changes_partition_table(&self) -> bool {
        match self {
            Self::Write(name, ..) | Self::Erase(name, ..) => {
                name.eq_ignore_ascii_case("PGPT") || name.eq_ignore_ascii_case("SGPT")
            }
            _ => false,
        }
    }
}
struct Request {
    command: Command,
    reply: mpsc::Sender<Reply>,
}

/// Owns a DA connection until explicit close, transport failure, or last drop.
/// Commands execute in order on one worker; no USB protocol state crosses threads.
pub struct DaSession {
    sender: mpsc::SyncSender<Request>,
    operation: Mutex<()>,
    open: Arc<AtomicBool>,
    worker_id: std::thread::ThreadId,
}

impl DaSession {
    pub fn connect_on_port<P: MtkPort + 'static>(
        port: P,
        da: Vec<u8>,
        auth: Option<Vec<u8>>,
    ) -> Result<Self, String> {
        Self::connect_on_port_with_preloader(port, da, auth, None)
    }

    pub fn connect_on_port_with_preloader<P: MtkPort + 'static>(
        port: P, da: Vec<u8>, auth: Option<Vec<u8>>, preloader: Option<Vec<u8>>,
    ) -> Result<Self, String> {
        Self::connect_factory(|| Ok(port), da, auth, preloader)
    }

    #[cfg(any(feature = "penumbra-desktop", feature = "penumbra-winusb"))]
    pub fn connect_desktop(da: Vec<u8>, auth: Option<Vec<u8>>) -> Result<Self, String> {
        Self::connect_desktop_with_preloader(da, auth, None)
    }

    #[cfg(any(feature = "penumbra-desktop", feature = "penumbra-winusb"))]
    pub fn connect_desktop_with_preloader(
        da: Vec<u8>, auth: Option<Vec<u8>>, preloader: Option<Vec<u8>>,
    ) -> Result<Self, String> {
        Self::connect_factory(open_desktop_port, da, auth, preloader)
    }

    fn connect_factory<P: MtkPort + 'static>(
        factory: impl FnOnce() -> Result<P, String> + Send + 'static,
        da: Vec<u8>,
        auth: Option<Vec<u8>>,
        preloader: Option<Vec<u8>>,
    ) -> Result<Self, String> {
        validate_da(&da, auth.as_deref())?;
        validate_preloader(preloader.as_deref())?;
        let (sender, receiver) = mpsc::sync_channel::<Request>(1);
        let (ready_sender, ready_receiver) = mpsc::channel();
        let open = Arc::new(AtomicBool::new(false));
        let worker_open = open.clone();
        let worker = std::thread::Builder::new()
            .name("amtx-da-session".into())
            .spawn(move || {
                let _state = WorkerState(worker_open.clone());
                // Device borrows DA/auth from this worker stack for its entire life.
                let mut device =
                    match factory().and_then(|port| connect_da_with_preloader(port, &da, auth.as_deref(), preloader.as_deref())) {
                        Ok(device) => device,
                        Err(error) => {
                            let _ = ready_sender.send(Err(error));
                            return;
                        }
                    };
                let initial = list_partitions_connected(&mut device);
                if initial.is_err() {
                    let _ = device.port_mut().close();
                    let _ = ready_sender.send(initial);
                    return;
                }
                worker_open.store(true, Ordering::Release);
                if ready_sender.send(initial).is_err() {
                    worker_open.store(false, Ordering::Release);
                    let _ = device.port_mut().close();
                    return;
                }
                while let Ok(request) = receiver.recv() {
                    let closing = matches!(request.command, Command::Close);
                    let changes_table = request.command.changes_partition_table();
                    let result = match request.command {
                        Command::List => list_partitions_connected(&mut device),
                        Command::Write(partition, path, progress) => (|| {
                            validate_partition_name(&partition)?;
                            let mut image = std::fs::File::open(&path)
                                .map_err(|e| format!("Could not open image file: {e}"))?;
                            let size = image
                                .metadata()
                                .map_err(|e| format!("Could not inspect image file: {e}"))?
                                .len();
                            write_partition_connected(
                                &mut device,
                                &partition,
                                &mut image,
                                size,
                                progress,
                            )
                        })(),
                        Command::Read(partition, path, maximum_bytes, progress) => {
                            read_partition_connected(
                                &mut device,
                                &partition,
                                &path,
                                maximum_bytes,
                                progress,
                            )
                        }
                        Command::Erase(partition, progress) => {
                            erase_partition_connected(&mut device, &partition, progress)
                        }
                        Command::Close => Ok(Vec::new()),
                    };
                    // Any failure can leave the protocol desynchronized. Require reconnect.
                    // Upstream caches the table. A successful GPT mutation must
                    // reconnect before any later command can use that old map.
                    let stop = closing || changes_table || result.is_err();
                    if stop {
                        worker_open.store(false, Ordering::Release);
                        let _ = device.port_mut().close();
                    }
                    let _ = request.reply.send(result);
                    if stop {
                        break;
                    }
                }
                worker_open.store(false, Ordering::Release);
                let _ = device.port_mut().close();
            })
            .map_err(|e| format!("Could not start DA worker: {e}"))?;
        ready_receiver
            .recv()
            .map_err(|_| "DA connection worker stopped unexpectedly".to_owned())??;
        Ok(Self {
            sender,
            operation: Mutex::new(()),
            open,
            worker_id: worker.thread().id(),
        })
    }

    fn request(&self, command: Command) -> Reply {
        // JNI progress callbacks execute on this worker. Waiting for another
        // command from a synchronous callback would wait on the worker itself.
        if std::thread::current().id() == self.worker_id {
            return Err("DA operations cannot be called from a progress callback".into());
        }
        let _guard = self
            .operation
            .lock()
            .map_err(|_| "DA session is unavailable".to_owned())?;
        if !self.is_open() {
            return Err("DA session is closed; reconnect the device".into());
        }
        let (sender, receiver) = mpsc::channel();
        self.sender
            .send(Request {
                command,
                reply: sender,
            })
            .map_err(|_| {
                self.open.store(false, Ordering::Release);
                "DA worker stopped; reconnect the device".to_owned()
            })?;
        receiver.recv().map_err(|_| {
            self.open.store(false, Ordering::Release);
            "DA worker stopped; reconnect the device".to_owned()
        })?
    }

    pub fn is_open(&self) -> bool {
        self.open.load(Ordering::Acquire)
    }
    pub fn list_partitions(&self) -> Reply {
        self.request(Command::List)
    }
    pub fn write_partition(
        &self,
        partition: String,
        image_path: String,
        progress: Progress,
    ) -> Reply {
        self.request(Command::Write(partition, image_path, progress))
    }
    pub fn read_partition(
        &self,
        partition: String,
        output_path: String,
        maximum_bytes: u64,
        progress: Progress,
    ) -> Reply {
        self.request(Command::Read(
            partition,
            output_path,
            maximum_bytes,
            progress,
        ))
    }
    pub fn erase_partition(&self, partition: String, progress: Progress) -> Reply {
        self.request(Command::Erase(partition, progress))
    }
    pub fn close(&self) -> Result<(), String> {
        if !self.is_open() {
            return Ok(());
        }
        self.request(Command::Close).map(|_| ())
    }
}

impl Drop for DaSession {
    fn drop(&mut self) {
        let (reply, _) = mpsc::channel();
        let _ = self.sender.try_send(Request {
            command: Command::Close,
            reply,
        });
        // Disconnecting the last sender also terminates the worker if its queue was full.
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    #[cfg(any(feature = "penumbra-desktop", feature = "penumbra-winusb"))]
    fn invalid_preloader_is_rejected_before_opening_usb() {
        for preloader in [vec![], vec![0; 512]] {
            let result = DaSession::connect_factory(
                || -> Result<PortType, String> { panic!("USB must not open for invalid preloader") },
                vec![1], None, Some(preloader),
            );
            let error = result.err().expect("invalid preloader accepted");
            assert!(error.to_lowercase().contains("preloader"));
        }
        assert!(validate_preloader(None).is_ok());
    }

    #[test]
    fn only_gpt_mutations_invalidate_the_cached_partition_table() {
        assert!(
            Command::Write("PGPT".into(), "gpt.bin".into(), Box::new(|_, _| {}))
                .changes_partition_table()
        );
        assert!(Command::Erase("sgpt".into(), Box::new(|_, _| {})).changes_partition_table());
        assert!(
            !Command::Write("boot_a".into(), "boot.img".into(), Box::new(|_, _| {}))
                .changes_partition_table()
        );
        assert!(
            !Command::Read(
                "PGPT".into(),
                "backup.img".into(),
                4096,
                Box::new(|_, _| {})
            )
            .changes_partition_table()
        );
        assert!(!Command::List.changes_partition_table());
    }

    #[test]
    fn callback_reentry_rejects_before_waiting_for_the_operation_lock() {
        let (sender, _receiver) = mpsc::sync_channel(1);
        let session = DaSession {
            sender,
            operation: Mutex::new(()),
            open: Arc::new(AtomicBool::new(true)),
            worker_id: std::thread::current().id(),
        };
        let _operation = session.operation.lock().unwrap();
        assert_eq!(
            session.list_partitions().unwrap_err(),
            "DA operations cannot be called from a progress callback"
        );
        assert!(session.close().is_err());
    }
}
