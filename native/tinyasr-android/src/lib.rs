//! 官方 TinyASR Rust 运行时的 Android C ABI 封装。
//!
//! 上游 crate：`tinyasr` 0.1（Telegram TinyASR，Zipformer2 流式 transducer + 全上下文精修 + Silero VAD，
//! 零第三方依赖）。这里只做三件事：
//!
//! 1. 把 i16 PCM 转成 `f32` 并投递到内部识别线程（AudioRecord 线程绝不能阻塞在全上下文解码上）；
//! 2. 把 `Event::Commit / Replace / Partial / Language` 折叠成「已定稿 + 未定稿」两段文本，
//!    有变化就回调给 Kotlin 做实时草稿；
//! 3. `finish` 时排空队列、调用 `Session::finish`，返回拼接好的最终文本。
//!
//! `Session` 不是 `Send`，所以它只存在于识别线程内部；跨线程只传 `Vec<f32>` 和文本。

use std::ffi::{c_char, c_int, c_void, CStr, CString};
use std::fs;
use std::ptr;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::mpsc::{self, Sender};
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::{Duration, Instant};

use tinyasr::{Event, Files, Models, Options, Session, Word};

const LOG_TAG: &CStr = c"TinyAsrRust";
const ANDROID_LOG_INFO: c_int = 4;
const ANDROID_LOG_ERROR: c_int = 6;
const VERSION: &CStr = c"tinyasr 0.1.0 (android wrapper)";
/// 全上下文精修最多等这么久，避免异常情况下把上屏流程卡死
const FINISH_TIMEOUT: Duration = Duration::from_secs(20);
/// 解码线程数：手机上一颗大核带一颗中核最稳（与官方建议一致）
const DECODE_THREADS: usize = 2;

#[cfg(target_os = "android")]
extern "C" {
    fn __android_log_print(prio: c_int, tag: *const c_char, fmt: *const c_char, ...) -> c_int;
}

fn log(msg: &str) {
    #[cfg(target_os = "android")]
    {
        if let Ok(line) = CString::new(msg) {
            unsafe {
                __android_log_print(ANDROID_LOG_INFO, LOG_TAG.as_ptr(), c"%s".as_ptr(), line.as_ptr());
            }
        }
    }
    #[cfg(not(target_os = "android"))]
    {
        println!("[TinyAsrRust] {msg}");
    }
}

fn log_error(msg: &str) {
    #[cfg(target_os = "android")]
    {
        if let Ok(line) = CString::new(msg) {
            unsafe {
                __android_log_print(ANDROID_LOG_ERROR, LOG_TAG.as_ptr(), c"%s".as_ptr(), line.as_ptr());
            }
        }
    }
    #[cfg(not(target_os = "android"))]
    {
        eprintln!("[TinyAsrRust] {msg}");
    }
}

/// 第一遍流式草稿回调（对应 tinyasr.h 中的 tinyasr_partial_cb）
pub type PartialCallback = extern "C" fn(text: *const c_char, language: *const c_char, user_data: *mut c_void);

enum Msg {
    Start,
    Audio(Vec<f32>),
    Finish(Sender<String>),
    Stop,
}

/// 会话文本状态：已定稿词 + 未定稿词（Partial 是整段覆盖语义）
struct Text {
    committed: Vec<Word>,
    pending: Vec<Word>,
    lang: String,
    draft: String,
}

impl Text {
    fn new(lang: String) -> Text {
        Text { committed: Vec::new(), pending: Vec::new(), lang, draft: String::new() }
    }

    fn reset(&mut self) {
        self.committed.clear();
        self.pending.clear();
        self.draft.clear();
    }

    /// 按 `join` 规则拼接：join=true 的词前面不加空格（中文按字、高棉按音节）
    fn render(committed: &[Word], pending: &[Word]) -> String {
        let mut out = String::new();
        for word in committed.iter().chain(pending.iter()) {
            if !out.is_empty() && !word.join {
                out.push(' ');
            }
            out.push_str(&word.text);
        }
        out
    }
}

/// 识别线程与 JNI 回调共享的状态
struct Shared {
    text: Mutex<Text>,
    callback: AtomicUsize,
    user_data: AtomicUsize,
}

impl Shared {
    fn emit(&self, text: &str, lang: &str) {
        let raw = self.callback.load(Ordering::Acquire);
        if raw == 0 {
            return;
        }
        let callback: PartialCallback = unsafe { std::mem::transmute(raw) };
        let (Ok(text), Ok(lang)) = (CString::new(text), CString::new(lang)) else { return };
        callback(text.as_ptr(), lang.as_ptr(), self.user_data.load(Ordering::Relaxed) as *mut c_void);
    }

    fn text_lock(&self) -> std::sync::MutexGuard<'_, Text> {
        self.text.lock().unwrap_or_else(|poisoned| poisoned.into_inner())
    }

    /// 折叠事件并推送草稿（仅在文本或语种真的变化时回调）
    fn apply(&self, events: Vec<Event>) {
        let (draft, lang) = {
            let mut state = self.text_lock();
            for event in events {
                match event {
                    Event::Commit(words) => {
                        state.committed.extend(words);
                        state.pending.clear();
                    }
                    Event::Replace(words) => {
                        state.committed = words;
                        state.pending.clear();
                    }
                    Event::Partial { open, tail } => {
                        state.pending = open;
                        state.pending.extend(tail);
                    }
                    Event::Language(lang) => state.lang = lang,
                    Event::Eou { .. } => {}
                }
            }
            let draft = Text::render(&state.committed, &state.pending);
            if draft == state.draft {
                return;
            }
            state.draft = draft.clone();
            (draft, state.lang.clone())
        };
        self.emit(&draft, &lang);
    }
}

/// 识别线程：独占 `Session`，串行消费音频
fn worker(rx: mpsc::Receiver<Msg>, shared: Arc<Shared>, models: usize, langs: Vec<String>, start_lang: String) {
    // 模型由 tinyasr_create 泄漏成 'static，destroy 时才回收；只读，可安全跨线程共享
    let models: &'static Models = unsafe { &*(models as *const Models) };
    let allowed: Vec<&str> = langs.iter().map(|code| code.as_str()).collect();
    let mut session: Option<Session<'static>> = None;

    while let Ok(msg) = rx.recv() {
        match msg {
            Msg::Start => {
                let epoch = Instant::now();
                let options = Options {
                    start_lang: start_lang.clone(),
                    clock: Some(Box::new(move || epoch.elapsed().as_secs_f64())),
                    decode_rtf: 0.15,
                    beam: tinyasr::DEFAULT_BEAM,
                    // 手机端优先省电：停顿处的 end-of-turn 只跑一次短窗口
                    low_cpu: true,
                };
                let new_session = Session::new(models, &allowed, options);
                {
                    let mut state = shared.text_lock();
                    state.reset();
                    state.lang = new_session.lang().to_string();
                }
                let lang = shared.text_lock().lang.clone();
                session = Some(new_session);
                log(&format!("start: 会话已创建，语种={lang}"));
                shared.emit("", &lang);
            }
            Msg::Audio(pcm) => {
                if let Some(active) = session.as_mut() {
                    let events = active.push(&pcm);
                    shared.apply(events);
                }
            }
            Msg::Finish(reply) => {
                let text = match session.take() {
                    Some(mut active) => {
                        let events = active.finish();
                        shared.apply(events);
                        let state = shared.text_lock();
                        Text::render(&state.committed, &state.pending)
                    }
                    None => String::new(),
                };
                log(&format!("finish: 最终文本 {} 字", text.chars().count()));
                let _ = reply.send(text);
            }
            Msg::Stop => {
                log("stop: 识别线程退出");
                break;
            }
        }
    }
}

pub struct TinyAsrHandle {
    models: *mut Models,
    tx: Sender<Msg>,
    worker: Mutex<Option<thread::JoinHandle<()>>>,
    shared: Arc<Shared>,
}

unsafe fn handle_ref<'a>(handle: *mut TinyAsrHandle) -> Option<&'a TinyAsrHandle> {
    if handle.is_null() {
        None
    } else {
        Some(&*handle)
    }
}

unsafe fn read_cstr(value: *const c_char) -> Option<String> {
    if value.is_null() {
        return None;
    }
    CStr::from_ptr(value).to_str().ok().map(|text| text.to_string())
}

#[no_mangle]
pub extern "C" fn tinyasr_create(tzf_path: *const c_char, vad_path: *const c_char, langs: *const c_char) -> *mut TinyAsrHandle {
    let (Some(tzf_path), Some(vad_path)) = (unsafe { read_cstr(tzf_path) }, unsafe { read_cstr(vad_path) }) else {
        log_error("create: 模型路径为空");
        return ptr::null_mut();
    };

    let asr = match fs::read(&tzf_path) {
        Ok(bytes) => bytes,
        Err(error) => {
            log_error(&format!("create: 读取 {tzf_path} 失败：{error}"));
            return ptr::null_mut();
        }
    };
    let vad = match fs::read(&vad_path) {
        Ok(bytes) => bytes,
        Err(error) => {
            log_error(&format!("create: 读取 {vad_path} 失败：{error}"));
            return ptr::null_mut();
        }
    };

    let started = Instant::now();
    let mut models = match Models::load(Files { asr: &asr, vad: &vad }) {
        Ok(models) => models,
        Err(reason) => {
            log_error(&format!("create: 模型加载失败：{reason}"));
            return ptr::null_mut();
        }
    };
    drop(asr);
    drop(vad);
    models.set_threads(DECODE_THREADS);

    let available: Vec<String> = models.langs().iter().map(|code| code.to_string()).collect();
    log(&format!(
        "create: TinyASR v{} 已加载（{} ms，线程 {}，语种 {:?}，流式分块 {} ms）",
        tinyasr::version(),
        started.elapsed().as_millis(),
        DECODE_THREADS,
        available,
        models.chunk_ms()
    ));

    // 只保留模型里真实存在的语种；"zh" 之类不在模型内时退回「全部语种」
    let requested: Vec<String> = unsafe { read_cstr(langs) }
        .unwrap_or_default()
        .split(',')
        .map(|code| code.trim().to_string())
        .filter(|code| !code.is_empty())
        .collect();
    let wanted: Vec<String> = requested
        .iter()
        .filter(|code| available.iter().any(|own| own.eq_ignore_ascii_case(code)))
        .cloned()
        .collect();
    if !requested.is_empty() && wanted.len() != requested.len() {
        log(&format!("create: 请求语种 {requested:?} 不在模型内，按全部语种识别"));
    }
    let start_lang = wanted
        .first()
        .cloned()
        .or_else(|| available.first().cloned())
        .unwrap_or_default();

    let models_ptr = Box::into_raw(Box::new(models));
    // 裸指针不是 Send，转成地址再交给识别线程（模型创建后只读）
    let models_addr = models_ptr as usize;
    let shared = Arc::new(Shared {
        text: Mutex::new(Text::new(start_lang.clone())),
        callback: AtomicUsize::new(0),
        user_data: AtomicUsize::new(0),
    });

    let (tx, rx) = mpsc::channel();
    let worker_shared = Arc::clone(&shared);
    let worker_langs = wanted.clone();
    let worker_start_lang = start_lang.clone();
    let thread = thread::Builder::new()
        .name("tinyasr".to_string())
        .spawn(move || worker(rx, worker_shared, models_addr, worker_langs, worker_start_lang));

    match thread {
        Ok(worker) => Box::into_raw(Box::new(TinyAsrHandle {
            models: models_ptr,
            tx,
            worker: Mutex::new(Some(worker)),
            shared,
        })),
        Err(error) => {
            log_error(&format!("create: 识别线程启动失败：{error}"));
            unsafe { drop(Box::from_raw(models_ptr)) };
            ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "C" fn tinyasr_set_partial_callback(handle: *mut TinyAsrHandle, callback: Option<PartialCallback>, user_data: *mut c_void) {
    let Some(handle) = (unsafe { handle_ref(handle) }) else { return };
    match callback {
        Some(callback) => {
            handle.shared.user_data.store(user_data as usize, Ordering::Relaxed);
            handle.shared.callback.store(callback as usize, Ordering::Release);
            log("set_partial_callback: 已注册草稿回调");
        }
        None => {
            handle.shared.callback.store(0, Ordering::Release);
            log("set_partial_callback: 已注销草稿回调");
        }
    }
}

#[no_mangle]
pub extern "C" fn tinyasr_start(handle: *mut TinyAsrHandle) -> i32 {
    let Some(handle) = (unsafe { handle_ref(handle) }) else { return -1 };
    match handle.tx.send(Msg::Start) {
        Ok(()) => 0,
        Err(_) => -2,
    }
}

#[no_mangle]
pub extern "C" fn tinyasr_feed(handle: *mut TinyAsrHandle, samples: *const i16, count: i32) -> i32 {
    let Some(handle) = (unsafe { handle_ref(handle) }) else { return -1 };
    if samples.is_null() || count <= 0 {
        return -1;
    }
    let input = unsafe { std::slice::from_raw_parts(samples, count as usize) };
    // PCM16 -> f32 [-1, 1]；入队后 AudioRecord 线程立刻返回
    let pcm: Vec<f32> = input.iter().map(|&sample| sample as f32 / 32768.0).collect();
    match handle.tx.send(Msg::Audio(pcm)) {
        Ok(()) => 0,
        Err(_) => -2,
    }
}

#[no_mangle]
pub extern "C" fn tinyasr_finish(handle: *mut TinyAsrHandle) -> *mut c_char {
    let Some(handle) = (unsafe { handle_ref(handle) }) else { return ptr::null_mut() };
    let (reply_tx, reply_rx) = mpsc::channel();
    if handle.tx.send(Msg::Finish(reply_tx)).is_err() {
        return ptr::null_mut();
    }
    let text = reply_rx.recv_timeout(FINISH_TIMEOUT).unwrap_or_default();
    match CString::new(text) {
        Ok(text) => text.into_raw(),
        Err(_) => ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "C" fn tinyasr_string_free(text: *mut c_char) {
    if !text.is_null() {
        unsafe { drop(CString::from_raw(text)) };
    }
}

#[no_mangle]
pub extern "C" fn tinyasr_destroy(handle: *mut TinyAsrHandle) {
    if handle.is_null() {
        return;
    }
    let owned = unsafe { Box::from_raw(handle) };
    let _ = owned.tx.send(Msg::Stop);
    if let Ok(mut slot) = owned.worker.lock() {
        if let Some(worker) = slot.take() {
            let _ = worker.join();
        }
    }
    unsafe { drop(Box::from_raw(owned.models)) };
    log("destroy: 已释放模型与识别线程");
}

#[no_mangle]
pub extern "C" fn tinyasr_version() -> *const c_char {
    VERSION.as_ptr()
}

#[no_mangle]
pub extern "C" fn tinyasr_is_stub() -> i32 {
    0
}
