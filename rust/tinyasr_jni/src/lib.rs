use jni::objects::{JClass, JFloatArray, JString};
use jni::sys::{jboolean, jfloat, jint, jlong, jstring};
use jni::JNIEnv;
use std::path::Path;
use std::time::Instant;

const VAD_CHUNK_SAMPLES: usize = 512;
const MIN_LID_SPEECH_SAMPLES: usize = 8_000; // 0.5 s of active speech at 16 kHz

struct VadHolder {
    vad: tinyasr::Vad,
    state: tinyasr::VadState,
}

fn escape_json(input: &str) -> String {
    let mut out = String::with_capacity(input.len() + 8);
    for c in input.chars() {
        match c {
            '"' => out.push_str("\\\""),
            '\\' => out.push_str("\\\\"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '\t' => out.push_str("\\t"),
            c if (c as u32) < 0x20 => {
                out.push_str(&format!("\\u{:04x}", c as u32));
            }
            c => out.push(c),
        }
    }
    out
}

fn to_jstring(env: &mut JNIEnv, value: &str) -> jstring {
    env.new_string(value)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn get_rust_string(env: &mut JNIEnv, s: &JString) -> Result<String, String> {
    env.get_string(s)
        .map(Into::into)
        .map_err(|e| format!("Failed to read JNI string: {e}"))
}

fn push_words_json(out: &mut String, words: &[tinyasr::Word]) {
    out.push('[');
    for (i, w) in words.iter().enumerate() {
        if i > 0 {
            out.push(',');
        }
        out.push_str(&format!(
            "{{\"text\":\"{}\",\"start\":{:.3},\"end\":{:.3},\"join\":{}}}",
            escape_json(&w.text),
            if w.start.is_finite() { w.start } else { 0.0 },
            if w.end.is_finite() { w.end } else { 0.0 },
            w.join
        ));
    }
    out.push(']');
}

fn serialize_events_json(events: &[tinyasr::Event]) -> String {
    serialize_events_json_timed(events, None)
}

fn serialize_events_json_timed(events: &[tinyasr::Event], elapsed_ms: Option<u128>) -> String {
    let mut out = String::from("{\"ok\":true,\"events\":[");
    for (idx, ev) in events.iter().enumerate() {
        if idx > 0 {
            out.push(',');
        }
        match ev {
            tinyasr::Event::Commit(words) => {
                out.push_str("{\"type\":\"commit\",\"words\":");
                push_words_json(&mut out, words);
                out.push('}');
            }
            tinyasr::Event::Replace(words) => {
                out.push_str("{\"type\":\"replace\",\"words\":");
                push_words_json(&mut out, words);
                out.push('}');
            }
            tinyasr::Event::Partial { open, tail } => {
                out.push_str("{\"type\":\"partial\",\"open\":");
                push_words_json(&mut out, open);
                out.push_str(",\"tail\":");
                push_words_json(&mut out, tail);
                out.push('}');
            }
            tinyasr::Event::Eou { at, p } => {
                out.push_str(&format!(
                    "{{\"type\":\"eou\",\"at\":{:.3},\"p\":{:.4}}}",
                    if at.is_finite() { *at } else { 0.0 },
                    if p.is_finite() { *p } else { 0.0 }
                ));
            }
        }
    }
    if let Some(ms) = elapsed_ms {
        out.push_str(&format!("],\"elapsedMs\":{}}}", ms));
    } else {
        out.push_str("]}");
    }
    out
}

#[cfg(any(target_os = "android", target_os = "linux"))]
fn parse_cpu_list(raw: &str) -> Vec<usize> {
    let mut cpus = Vec::new();
    for token in raw.split(|c: char| c == ',' || c.is_whitespace()) {
        let part = token.trim();
        if part.is_empty() {
            continue;
        }
        if let Some((start_s, end_s)) = part.split_once('-') {
            if let (Ok(a), Ok(b)) = (start_s.parse::<usize>(), end_s.parse::<usize>()) {
                if a <= b && b - a < 256 {
                    cpus.extend(a..=b);
                }
            }
        } else if let Ok(cpu) = part.parse::<usize>() {
            cpus.push(cpu);
        }
    }
    cpus
}

/// Pins the current thread (and consequently tinyasr worker threads spawned from it)
/// to the fastest uniform cpufreq core cluster on heterogeneous big.LITTLE SoCs.
#[cfg(any(target_os = "android", target_os = "linux"))]
fn pin_to_fast_cores() -> Vec<usize> {
    let Ok(entries) = std::fs::read_dir("/sys/devices/system/cpu/cpufreq") else {
        return Vec::new();
    };
    let mut clusters: Vec<(u64, Vec<usize>)> = Vec::new();
    for entry in entries.flatten() {
        let name = entry.file_name();
        if !name.to_string_lossy().starts_with("policy") {
            continue;
        }
        let dir = entry.path();
        let Ok(freq_raw) = std::fs::read_to_string(dir.join("cpuinfo_max_freq")) else {
            continue;
        };
        let Ok(freq_khz) = freq_raw.trim().parse::<u64>() else {
            continue;
        };
        let Ok(cpus_raw) = std::fs::read_to_string(dir.join("related_cpus")) else {
            continue;
        };
        let cpus = parse_cpu_list(&cpus_raw);
        if !cpus.is_empty() {
            clusters.push((freq_khz, cpus));
        }
    }
    if clusters.len() < 2 {
        return Vec::new();
    }
    clusters.sort_by(|a, b| b.0.cmp(&a.0));
    let chosen: Vec<usize> = if clusters[0].1.len() >= 2 {
        clusters[0].1.clone()
    } else if clusters[1].1.len() >= 2 {
        // On 1+3+4 SoCs keep workers inside one fast clock domain so tinyasr's timed spin stays optimal.
        clusters[1].1.clone()
    } else {
        clusters[0].1.clone()
    };
    if chosen.is_empty() {
        return Vec::new();
    }
    unsafe {
        let mut set: libc::cpu_set_t = core::mem::MaybeUninit::zeroed().assume_init();
        libc::CPU_ZERO(&mut set);
        for &cpu in &chosen {
            if cpu < libc::CPU_SETSIZE as usize {
                libc::CPU_SET(cpu, &mut set);
            }
        }
        let rc = libc::sched_setaffinity(0, core::mem::size_of::<libc::cpu_set_t>(), &set);
        if rc == 0 {
            return chosen;
        }
    }
    Vec::new()
}

#[cfg(not(any(target_os = "android", target_os = "linux")))]
fn pin_to_fast_cores() -> Vec<usize> {
    Vec::new()
}

fn verify_core_assets_impl(
    vad_path: &str,
    lid_path: &str,
    para_path: &str,
) -> Result<String, String> {
    let started = Instant::now();

    let vad_bytes = std::fs::read(Path::new(vad_path))
        .map_err(|e| format!("Failed to read Silero VAD file ({vad_path}): {e}"))?;
    let vad = tinyasr::Vad::from_onnx(&vad_bytes)
        .map_err(|e| format!("Silero VAD load error: {e}"))?;

    let mut vad_state = tinyasr::VadState::new();
    let silence_chunk = [0.0f32; VAD_CHUNK_SAMPLES];
    let vad_silence_prob = vad.chunk(&mut vad_state, &silence_chunk);
    if !vad_silence_prob.is_finite() {
        return Err("Silero VAD returned non-finite probability".to_string());
    }

    let mut lid = tinyasr::lid::Model::from_file(Path::new(lid_path))
        .map_err(|e| format!("TinyLID load error: {e}"))?;
    lid.set_vad(&vad_bytes)
        .map_err(|e| format!("TinyLID set_vad error: {e}"))?;
    if !lid.has_vad() {
        return Err("TinyLID failed to attach Silero VAD".to_string());
    }

    let lid_languages_count = lid.languages().len();
    let silence_1s = vec![0.0f32; tinyasr::SAMPLE_RATE as usize];
    let _speech_ranges = lid.speech_ranges(&silence_1s);
    let probs = lid.predict(&silence_1s, tinyasr::lid::Mode::Fast);
    if probs.len() != lid_languages_count {
        return Err(format!(
            "TinyLID output mismatch: expected {lid_languages_count} scores, got {}",
            probs.len()
        ));
    }

    let para_bytes = std::fs::read(Path::new(para_path))
        .map_err(|e| format!("Failed to read TinyPAR file ({para_path}): {e}"))?;
    if para_bytes.len() < 12 || &para_bytes[0..8] != b"TPAR4\0\0\0" {
        return Err("TinyPAR file does not have expected TPAR4 header".to_string());
    }
    let header_len =
        u32::from_le_bytes([para_bytes[8], para_bytes[9], para_bytes[10], para_bytes[11]]) as usize;
    if header_len == 0 || header_len > para_bytes.len().saturating_sub(12) {
        return Err("TinyPAR file header length is truncated or invalid".to_string());
    }

    let elapsed_ms = started.elapsed().as_millis();
    Ok(format!(
        "{{\"ok\":true,\"tinyasrApiVersion\":{},\"sampleRate\":{},\"nativeArch\":\"{}\",\"lidLanguagesCount\":{},\"lidHasVad\":{},\"vadSilenceProb\":{:.5},\"paraHeaderValid\":true,\"paraBytes\":{},\"elapsedMs\":{}}}",
        tinyasr::version(),
        tinyasr::SAMPLE_RATE,
        escape_json(std::env::consts::ARCH),
        lid_languages_count,
        lid.has_vad(),
        vad_silence_prob,
        para_bytes.len(),
        elapsed_ms
    ))
}

#[no_mangle]
pub extern "system" fn Java_com_capson_app_nativebridge_TinyAsrNative_nativeGetEngineInfo(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let payload = format!(
        "{{\"tinyasrApiVersion\":{},\"expectedSampleRate\":{},\"nativeArch\":\"{}\",\"vadChunkSamples\":{}}}",
        tinyasr::version(),
        tinyasr::SAMPLE_RATE,
        escape_json(std::env::consts::ARCH),
        VAD_CHUNK_SAMPLES,
    );
    to_jstring(&mut env, &payload)
}

#[no_mangle]
pub extern "system" fn Java_com_capson_app_nativebridge_TinyAsrNative_nativeVerifyCoreAssets(
    mut env: JNIEnv,
    _class: JClass,
    vad_path: JString,
    lid_path: JString,
    para_path: JString,
) -> jstring {
    let result = (|| -> Result<String, String> {
        let vad = get_rust_string(&mut env, &vad_path)?;
        let lid = get_rust_string(&mut env, &lid_path)?;
        let para = get_rust_string(&mut env, &para_path)?;
        verify_core_assets_impl(&vad, &lid, &para)
    })();

    let json = match result {
        Ok(ok_json) => ok_json,
        Err(err_msg) => format!("{{\"ok\":false,\"error\":\"{}\"}}", escape_json(&err_msg)),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_capson_app_nativebridge_TinyAsrNative_nativeVadCreate(
    mut env: JNIEnv,
    _class: JClass,
    vad_path: JString,
) -> jlong {
    let Ok(path) = get_rust_string(&mut env, &vad_path) else {
        return 0;
    };
    let Ok(bytes) = std::fs::read(Path::new(&path)) else {
        return 0;
    };
    let Ok(vad) = tinyasr::Vad::from_onnx(&bytes) else {
        return 0;
    };
    let holder = Box::new(VadHolder {
        vad,
        state: tinyasr::VadState::new(),
    });
    Box::into_raw(holder) as jlong
}

#[no_mangle]
pub extern "system" fn Java_com_capson_app_nativebridge_TinyAsrNative_nativeVadReset(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if handle == 0 {
        return;
    }
    let holder = unsafe { &mut *(handle as *mut VadHolder) };
    holder.state = tinyasr::VadState::new();
}

#[no_mangle]
pub extern "system" fn Java_com_capson_app_nativebridge_TinyAsrNative_nativeVadProcess(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
    samples: JFloatArray,
) -> jfloat {
    if handle == 0 {
        return -1.0;
    }
    let Ok(len) = env.get_array_length(&samples) else {
        return -1.0;
    };
    if len as usize != VAD_CHUNK_SAMPLES {
        return -1.0;
    }
    let mut chunk = [0.0f32; VAD_CHUNK_SAMPLES];
    if env.get_float_array_region(&samples, 0, &mut chunk).is_err() {
        return -1.0;
    }
    let holder = unsafe { &mut *(handle as *mut VadHolder) };
    holder.vad.chunk(&mut holder.state, &chunk)
}

#[no_mangle]
pub extern "system" fn Java_com_capson_app_nativebridge_TinyAsrNative_nativeVadDestroy(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if handle == 0 {
        return;
    }
    unsafe {
        drop(Box::from_raw(handle as *mut VadHolder));
    }
}

#[no_mangle]
pub extern "system" fn Java_com_capson_app_nativebridge_TinyAsrNative_nativeLidCreate(
    mut env: JNIEnv,
    _class: JClass,
    lid_path: JString,
    vad_path: JString,
    threads: jint,
) -> jlong {
    let Ok(lid_p) = get_rust_string(&mut env, &lid_path) else {
        return 0;
    };
    let Ok(vad_p) = get_rust_string(&mut env, &vad_path) else {
        return 0;
    };
    let Ok(vad_bytes) = std::fs::read(Path::new(&vad_p)) else {
        return 0;
    };
    let Ok(mut model) = tinyasr::lid::Model::from_file(Path::new(&lid_p)) else {
        return 0;
    };
    if model.set_vad(&vad_bytes).is_err() {
        return 0;
    }
    model.set_threads((threads as usize).clamp(1, 4));
    Box::into_raw(Box::new(model)) as jlong
}

#[no_mangle]
pub extern "system" fn Java_com_capson_app_nativebridge_TinyAsrNative_nativeLidDetect(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    audio_16k: JFloatArray,
    candidates_csv: JString,
) -> jstring {
    let outcome = (|| -> Result<String, String> {
        if handle == 0 {
            return Err("TinyLID model is not initialized".to_string());
        }
        let len = env
            .get_array_length(&audio_16k)
            .map_err(|e| format!("Failed to inspect audio array: {e}"))? as usize;
        if len == 0 {
            return Ok("{\"ok\":false,\"noSpeech\":true,\"speechSamples\":0}".to_string());
        }
        let mut audio = vec![0.0f32; len];
        env.get_float_array_region(&audio_16k, 0, &mut audio)
            .map_err(|e| format!("Failed to read audio samples: {e}"))?;
        let csv = get_rust_string(&mut env, &candidates_csv)?;

        let model = unsafe { &*(handle as *const tinyasr::lid::Model) };
        let speech = model.speech(&audio);
        let speech_len = speech.as_ref().map_or(audio.len(), |s| s.len());
        if speech_len < MIN_LID_SPEECH_SAMPLES {
            return Ok(format!(
                "{{\"ok\":false,\"noSpeech\":true,\"speechSamples\":{speech_len}}}"
            ));
        }

        let candidates: Vec<&str> = csv
            .split(',')
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .collect();

        let speech_slice = speech.as_deref().unwrap_or(&audio);
        let started = Instant::now();
        let detected = model.detect(&audio, &candidates);
        let raw_probs = model.predict_parallel(speech_slice, tinyasr::lid::Mode::Fast);
        let restricted = if candidates.is_empty() {
            raw_probs
        } else {
            model.restrict(&raw_probs, &candidates)
        };
        let top = model.top(&restricted, 3);
        let elapsed_ms = started.elapsed().as_millis();

        let Some((lang, confidence)) = detected else {
            return Ok(format!(
                "{{\"ok\":false,\"noSpeech\":true,\"speechSamples\":{speech_len}}}"
            ));
        };

        let mut top_json = String::from("[");
        for (idx, (t_lang, t_prob)) in top.iter().enumerate() {
            if idx > 0 {
                top_json.push(',');
            }
            top_json.push_str(&format!(
                "{{\"lang\":\"{}\",\"p\":{:.4}}}",
                escape_json(t_lang),
                t_prob
            ));
        }
        top_json.push(']');

        Ok(format!(
            "{{\"ok\":true,\"noSpeech\":false,\"language\":\"{}\",\"confidence\":{:.4},\"speechSamples\":{},\"elapsedMs\":{},\"top\":{}}}",
            escape_json(&lang),
            confidence,
            speech_len,
            elapsed_ms,
            top_json
        ))
    })();

    let json = match outcome {
        Ok(s) => s,
        Err(e) => format!(
            "{{\"ok\":false,\"noSpeech\":false,\"error\":\"{}\"}}",
            escape_json(&e)
        ),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_capson_app_nativebridge_TinyAsrNative_nativeLidDestroy(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if handle == 0 {
        return;
    }
    unsafe {
        drop(Box::from_raw(handle as *mut tinyasr::lid::Model));
    }
}

#[no_mangle]
pub extern "system" fn Java_com_capson_app_nativebridge_TinyAsrNative_nativeInspectAsrPack(
    mut env: JNIEnv,
    _class: JClass,
    tzf_path: JString,
    vad_path: JString,
) -> jstring {
    let outcome = (|| -> Result<String, String> {
        let tzf = get_rust_string(&mut env, &tzf_path)?;
        let vad = get_rust_string(&mut env, &vad_path)?;
        let started = Instant::now();
        let models = tinyasr::Models::load_file(Path::new(&tzf), Path::new(&vad))
            .map_err(|e| format!("Invalid TinyASR model pack: {e}"))?;
        let langs = models.langs();
        let chunk_ms = models.chunk_ms();
        let elapsed_ms = started.elapsed().as_millis();

        let mut langs_json = String::from("[");
        for (i, code) in langs.iter().enumerate() {
            if i > 0 {
                langs_json.push(',');
            }
            langs_json.push('"');
            langs_json.push_str(&escape_json(code));
            langs_json.push('"');
        }
        langs_json.push(']');

        Ok(format!(
            "{{\"ok\":true,\"langs\":{},\"chunkMs\":{},\"elapsedMs\":{}}}",
            langs_json, chunk_ms, elapsed_ms
        ))
    })();

    let json = match outcome {
        Ok(s) => s,
        Err(e) => format!("{{\"ok\":false,\"error\":\"{}\"}}", escape_json(&e)),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_capson_app_nativebridge_TinyAsrNative_nativeAsrLoadModels(
    mut env: JNIEnv,
    _class: JClass,
    tzf_path: JString,
    vad_path: JString,
    para_path: JString,
    threads: jint,
) -> jstring {
    let outcome = (|| -> Result<String, String> {
        let tzf = get_rust_string(&mut env, &tzf_path)?;
        let vad = get_rust_string(&mut env, &vad_path)?;
        let para = get_rust_string(&mut env, &para_path)?;

        let pinned = pin_to_fast_cores();

        let started = Instant::now();
        let mut models = tinyasr::Models::load_file(Path::new(&tzf), Path::new(&vad))
            .map_err(|e| format!("Models::load_file error: {e}"))?;

        let para_loaded = if !para.trim().is_empty() {
            models.set_para_file(Some(Path::new(&para))).is_ok()
        } else {
            false
        };
        let requested_threads = (threads as usize).clamp(1, 4);
        let effective_threads = if pinned.is_empty() {
            requested_threads
        } else {
            requested_threads.min(pinned.len().max(1))
        };
        models.set_threads(effective_threads);

        let langs: Vec<String> = models.langs().iter().map(|s| (*s).to_string()).collect();
        let chunk_ms = models.chunk_ms();
        let handle = Box::into_raw(Box::new(models)) as jlong;
        let elapsed_ms = started.elapsed().as_millis();

        let mut langs_json = String::from("[");
        for (i, code) in langs.iter().enumerate() {
            if i > 0 {
                langs_json.push(',');
            }
            langs_json.push('"');
            langs_json.push_str(&escape_json(code));
            langs_json.push('"');
        }
        langs_json.push(']');

        Ok(format!(
            "{{\"ok\":true,\"handle\":{},\"langs\":{},\"chunkMs\":{},\"paraLoaded\":{},\"elapsedMs\":{}}}",
            handle, langs_json, chunk_ms, para_loaded, elapsed_ms
        ))
    })();

    let json = match outcome {
        Ok(s) => s,
        Err(e) => format!("{{\"ok\":false,\"error\":\"{}\"}}", escape_json(&e)),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_capson_app_nativebridge_TinyAsrNative_nativeAsrModelsDestroy(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if handle == 0 {
        return;
    }
    unsafe {
        drop(Box::from_raw(handle as *mut tinyasr::Models));
    }
}

#[no_mangle]
pub extern "system" fn Java_com_capson_app_nativebridge_TinyAsrNative_nativeAsrSessionCreate(
    mut env: JNIEnv,
    _class: JClass,
    models_handle: jlong,
    lang: JString,
    beam: jint,
    low_cpu: jboolean,
) -> jstring {
    let outcome = (|| -> Result<String, String> {
        if models_handle == 0 {
            return Err("ASR models handle is null".to_string());
        }
        let lang_str = get_rust_string(&mut env, &lang)?;
        // Caller guarantees models_handle outlives all created sessions.
        let models: &'static tinyasr::Models =
            unsafe { &*(models_handle as *const tinyasr::Models) };
        let opts = tinyasr::Options {
            beam: if beam <= 0 {
                tinyasr::DEFAULT_BEAM
            } else {
                (beam as usize).clamp(1, 8)
            },
            low_cpu: low_cpu != 0,
            ..Default::default()
        };
        let session = tinyasr::Session::new(models, &lang_str, opts)?;
        let resolved_lang = session.lang().to_string();
        let handle = Box::into_raw(Box::new(session)) as jlong;
        Ok(format!(
            "{{\"ok\":true,\"handle\":{},\"lang\":\"{}\"}}",
            handle,
            escape_json(&resolved_lang)
        ))
    })();

    let json = match outcome {
        Ok(s) => s,
        Err(e) => format!("{{\"ok\":false,\"error\":\"{}\"}}", escape_json(&e)),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_capson_app_nativebridge_TinyAsrNative_nativeAsrSessionPush(
    mut env: JNIEnv,
    _class: JClass,
    session_handle: jlong,
    pcm_16k: JFloatArray,
) -> jstring {
    let outcome = (|| -> Result<String, String> {
        if session_handle == 0 {
            return Err("ASR session handle is null".to_string());
        }
        let len = env
            .get_array_length(&pcm_16k)
            .map_err(|e| format!("Failed to read audio chunk length: {e}"))? as usize;
        if len == 0 {
            return Ok("{\"ok\":true,\"events\":[]}".to_string());
        }
        let mut pcm = vec![0.0f32; len];
        env.get_float_array_region(&pcm_16k, 0, &mut pcm)
            .map_err(|e| format!("Failed to copy PCM samples: {e}"))?;

        let started = Instant::now();
        let session = unsafe { &mut *(session_handle as *mut tinyasr::Session<'static>) };
        let events = session.push(&pcm);
        let elapsed_ms = started.elapsed().as_millis();
        Ok(serialize_events_json_timed(&events, Some(elapsed_ms)))
    })();

    let json = match outcome {
        Ok(s) => s,
        Err(e) => format!("{{\"ok\":false,\"error\":\"{}\"}}", escape_json(&e)),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_capson_app_nativebridge_TinyAsrNative_nativeAsrSessionFinish(
    mut env: JNIEnv,
    _class: JClass,
    session_handle: jlong,
) -> jstring {
    let outcome = (|| -> Result<String, String> {
        if session_handle == 0 {
            return Err("ASR session handle is null".to_string());
        }
        let session = unsafe { &mut *(session_handle as *mut tinyasr::Session<'static>) };
        let events = session.finish();
        Ok(serialize_events_json(&events))
    })();

    let json = match outcome {
        Ok(s) => s,
        Err(e) => format!("{{\"ok\":false,\"error\":\"{}\"}}", escape_json(&e)),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_capson_app_nativebridge_TinyAsrNative_nativeAsrSessionDestroy(
    _env: JNIEnv,
    _class: JClass,
    session_handle: jlong,
) {
    if session_handle == 0 {
        return;
    }
    unsafe {
        drop(Box::from_raw(
            session_handle as *mut tinyasr::Session<'static>,
        ));
    }
}

#[no_mangle]
pub extern "system" fn Java_com_capson_app_nativebridge_TinyAsrNative_nativeFileTranscriptionCreate(
    mut env: JNIEnv,
    _class: JClass,
    models_handle: jlong,
    lang: JString,
    beam: jint,
) -> jstring {
    let outcome = (|| -> Result<String, String> {
        if models_handle == 0 {
            return Err("ASR models handle is null".to_string());
        }
        let lang_str = get_rust_string(&mut env, &lang)?;
        let models: &'static tinyasr::Models =
            unsafe { &*(models_handle as *const tinyasr::Models) };
        let effective_beam = if beam <= 0 {
            tinyasr::DEFAULT_BEAM
        } else {
            (beam as usize).clamp(1, 8)
        };
        let transcription = tinyasr::Transcription::new(models, &lang_str, effective_beam)?;
        let resolved_lang = transcription.lang().to_string();
        let handle = Box::into_raw(Box::new(transcription)) as jlong;
        Ok(format!(
            "{{\"ok\":true,\"handle\":{},\"lang\":\"{}\"}}",
            handle,
            escape_json(&resolved_lang)
        ))
    })();

    let json = match outcome {
        Ok(s) => s,
        Err(e) => format!("{{\"ok\":false,\"error\":\"{}\"}}", escape_json(&e)),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_capson_app_nativebridge_TinyAsrNative_nativeFileTranscriptionPush(
    mut env: JNIEnv,
    _class: JClass,
    file_handle: jlong,
    pcm_16k: JFloatArray,
) -> jstring {
    let outcome = (|| -> Result<String, String> {
        if file_handle == 0 {
            return Err("File transcription handle is null".to_string());
        }
        let len = env
            .get_array_length(&pcm_16k)
            .map_err(|e| format!("Failed to read audio chunk length: {e}"))? as usize;
        let trans = unsafe { &mut *(file_handle as *mut tinyasr::Transcription<'static>) };
        let started = Instant::now();
        if len > 0 {
            let mut pcm = vec![0.0f32; len];
            env.get_float_array_region(&pcm_16k, 0, &mut pcm)
                .map_err(|e| format!("Failed to copy PCM samples: {e}"))?;
            trans.push(&pcm);
        }
        let mut decoded: Vec<tinyasr::Word> = Vec::new();
        while let Some(piece) = trans.next() {
            decoded.extend(piece);
        }
        let elapsed_ms = started.elapsed().as_millis();
        let mut out = String::from("{\"ok\":true,\"words\":");
        push_words_json(&mut out, &decoded);
        out.push_str(&format!(
            ",\"positionSec\":{:.3},\"durationSec\":{:.3},\"elapsedMs\":{}}}",
            tinyasr::Transcription::position(trans),
            trans.duration(),
            elapsed_ms
        ));
        Ok(out)
    })();

    let json = match outcome {
        Ok(s) => s,
        Err(e) => format!("{{\"ok\":false,\"error\":\"{}\"}}", escape_json(&e)),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_capson_app_nativebridge_TinyAsrNative_nativeFileTranscriptionFinish(
    mut env: JNIEnv,
    _class: JClass,
    file_handle: jlong,
) -> jstring {
    let outcome = (|| -> Result<String, String> {
        if file_handle == 0 {
            return Err("File transcription handle is null".to_string());
        }
        let trans = unsafe { &mut *(file_handle as *mut tinyasr::Transcription<'static>) };
        let started = Instant::now();
        trans.finish();
        let mut decoded: Vec<tinyasr::Word> = Vec::new();
        while let Some(piece) = trans.next() {
            decoded.extend(piece);
        }
        let elapsed_ms = started.elapsed().as_millis();
        let mut out = String::from("{\"ok\":true,\"words\":");
        push_words_json(&mut out, &decoded);
        out.push_str(&format!(
            ",\"positionSec\":{:.3},\"durationSec\":{:.3},\"elapsedMs\":{}}}",
            tinyasr::Transcription::position(trans),
            trans.duration(),
            elapsed_ms
        ));
        Ok(out)
    })();

    let json = match outcome {
        Ok(s) => s,
        Err(e) => format!("{{\"ok\":false,\"error\":\"{}\"}}", escape_json(&e)),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_capson_app_nativebridge_TinyAsrNative_nativeFileTranscriptionDestroy(
    _env: JNIEnv,
    _class: JClass,
    file_handle: jlong,
) {
    if file_handle == 0 {
        return;
    }
    unsafe {
        drop(Box::from_raw(
            file_handle as *mut tinyasr::Transcription<'static>,
        ));
    }
}
