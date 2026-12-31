use jni::objects::{JClass, JFloatArray, JString};
use jni::sys::{jfloat, jlong, jstring};
use jni::JNIEnv;
use std::path::Path;
use std::time::Instant;

const VAD_CHUNK_SAMPLES: usize = 512;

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
