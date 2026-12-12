#!/usr/bin/env bash
# Downloads the offline Persian voice (Piper model + sherpa-onnx runtime) and wires it into the app.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
W="$(mktemp -d)"
cd "$W"
AUTH=()
[ -n "${GITHUB_TOKEN:-}" ] && AUTH=(-H "Authorization: Bearer $GITHUB_TOKEN")
api() { curl -fsSL --retry 3 "${AUTH[@]}" "$1"; }
# the newest numbered release (v1.x.y) that really ships the Android runtime; "latest" can be an unrelated tag
api "https://api.github.com/repos/k2-fsa/sherpa-onnx/releases?per_page=100" > releases.json
jq '[.[] | select(.tag_name | test("^v[0-9]+\\.[0-9]+\\.[0-9]+$")) | select(any(.assets[]; .name | test("android\\.tar\\.bz2$")))][0]' releases.json > release.json
TAG=$(jq -r .tag_name release.json)
echo "sherpa-onnx $TAG"
ANDROID_URL=$(jq -r '.assets[] | select(.name | test("android\\.tar\\.bz2$")) | .browser_download_url' release.json | head -1)
echo "runtime: $ANDROID_URL"
[ -n "$ANDROID_URL" ] || { echo "no android runtime asset in release $TAG"; exit 1; }
curl -fsSL --retry 3 -o android.tar.bz2 "$ANDROID_URL"
mkdir android && tar xjf android.tar.bz2 -C android
JNI=$(find android -type d -name jniLibs | head -1)
curl -fsSL --retry 3 -o Tts.kt "https://raw.githubusercontent.com/k2-fsa/sherpa-onnx/$TAG/sherpa-onnx/kotlin-api/Tts.kt"
VOICE=""
for V in vits-piper-fa_IR-gyro-medium vits-piper-fa_IR-amir-medium; do
  if curl -fsSL --retry 3 -o voice.tar.bz2 "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/$V.tar.bz2"; then VOICE=$V; break; fi
done
[ -n "$VOICE" ] || { echo "no Persian voice found"; exit 1; }
tar xjf voice.tar.bz2
MODEL=$(find "$VOICE" -name '*.onnx' | head -1)
# everything downloaded: now copy into the project
A="$ROOT/app/src/main"
mkdir -p "$A/assets/tts" "$A/jniLibs" "$A/java/com/k2fsa/sherpa/onnx"
cp "$MODEL" "$A/assets/tts/voice.onnx"
cp "$VOICE/tokens.txt" "$A/assets/tts/tokens.txt"
cp -r "$VOICE/espeak-ng-data" "$A/assets/tts/espeak-ng-data"
for ABI in arm64-v8a armeabi-v7a; do mkdir -p "$A/jniLibs/$ABI"; cp "$JNI/$ABI/"*.so "$A/jniLibs/$ABI/"; done
cp Tts.kt "$A/java/com/k2fsa/sherpa/onnx/Tts.kt"
cat > "$A/java/com/industrial/simulator/cabinet/SherpaVoice.kt" <<'KOTLIN'
package com.industrial.simulator.cabinet

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File

/** Offline Persian voice that lives inside the app; no phone TTS engine is needed. */
class SherpaVoice(private val context: Context) : VoiceEngine {
    private val tts: OfflineTts
    @Volatile private var job = 0
    @Volatile private var last = "هنوز چیزی گفته نشده"

    init {
        val dir = File(context.filesDir, "tts/espeak-ng-data")
        if (!File(dir, ".done").exists()) {
            copyAssets("tts/espeak-ng-data", dir)
            File(dir, ".done").writeText("1")
        }
        val vits = OfflineTtsVitsModelConfig(model = "tts/voice.onnx", tokens = "tts/tokens.txt", dataDir = dir.absolutePath)
        val config = OfflineTtsConfig(model = OfflineTtsModelConfig(vits = vits, numThreads = 2, debug = false, provider = "cpu"))
        tts = OfflineTts(assetManager = context.assets, config = config)
    }

    override fun info() = last

    private fun copyAssets(path: String, to: File) {
        val list = context.assets.list(path) ?: emptyArray()
        if (list.isEmpty()) {
            to.parentFile?.mkdirs()
            context.assets.open(path).use { input -> to.outputStream().use { input.copyTo(it) } }
        } else {
            to.mkdirs()
            list.forEach { copyAssets("$path/$it", File(to, it)) }
        }
    }

    override fun say(text: String): Boolean {
        val id = ++job
        Thread {
            try {
                val parts = text.split(Regex("(?<=[.!؟?\n])")).map { it.trim() }.filter { it.isNotEmpty() }
                for (p in parts) {
                    if (id != job) return@Thread
                    val audio = synchronized(tts) { tts.generate(text = p, sid = 0, speed = 0.95f) }
                    last = "samples=${audio.samples.size} rate=${audio.sampleRate} text=${p.take(20)}"
                    if (id != job) return@Thread
                    play(audio.samples, audio.sampleRate, id)
                    var wait = 0
                    while (wait < 300 && id == job) { Thread.sleep(30); wait += 30 }
                }
            } catch (t: Throwable) {
                last = "error: ${t.javaClass.simpleName}: ${t.message}".take(160)
                Log.e("SherpaVoice", "speech failed", t)
            }
        }.start()
        return true
    }

    private fun play(samples: FloatArray, rate: Int, id: Int) {
        if (samples.isEmpty()) { last += " (empty audio)"; return }
        // 16-bit PCM at a sensible level plays on every phone
        val peak = samples.maxOf { kotlin.math.abs(it) }
        val gain = if (peak > 0f) minOf(0.9f / peak, 8f) else 1f
        val pcm = ShortArray(samples.size) { (samples[it] * gain * 32767f).toInt().coerceIn(-32768, 32767).toShort() }
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(pcm.size * 2).setTransferMode(AudioTrack.MODE_STATIC).build()
        if (track.state != AudioTrack.STATE_INITIALIZED) { last += " (AudioTrack not initialised)"; track.release(); return }
        track.write(pcm, 0, pcm.size)
        track.play()
        val total = pcm.size * 1000L / rate
        var t = 0L
        while (t < total + 80 && id == job) { Thread.sleep(40); t += 40 }
        track.stop()
        track.release()
    }

    override fun shutdown() { job++ }
}
KOTLIN
echo "voice ready: $VOICE"
