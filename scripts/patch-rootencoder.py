#!/usr/bin/env python3
"""Apply CastDoo's stream-only watermark and independent recording patch to RootEncoder 2.8.1."""
from pathlib import Path
import sys

root = Path(sys.argv[1]).resolve()

render_mode = (root / "encoder/src/main/java/com/pedro/encoder/input/gl/render/RenderMode.kt").read_text()
main_render = (root / "encoder/src/main/java/com/pedro/encoder/input/gl/render/MainRender.kt").read_text()
gl_stream = (root / "library/src/main/java/com/pedro/library/view/GlStreamInterface.kt").read_text()
stream_base = (root / "library/src/main/java/com/pedro/library/base/StreamBase.kt").read_text()
versions = (root / "gradle/libs.versions.toml").read_text()
root_settings = (root / "settings.gradle.kts").read_text()
markers = [
    "STREAM_ONLY" in render_mode and "RECORD_ONLY" in render_mode,
    "isRecord: Boolean = false" in main_render,
    "mainRender.drawFilters(false, false)" in gl_stream and "mainRender.drawFilters(false, true)" in gl_stream,
    "recordEncoderStarted" in stream_base and "recordEncoderPrepared" in stream_base and "startRecordEncoder()" in stream_base,
    'agp = "9.5.0"' in versions and 'kotlin = "2.4.20"' in versions,
    "foojay-resolver-convention" not in root_settings,
]
if all(markers):
    print("RootEncoder 2.8.1 already has the CastDoo patch.")
    raise SystemExit(0)
if any(markers):
    raise SystemExit("RootEncoder patch is partially applied; clean the third_party/RootEncoder checkout and retry.")

def replace_once(rel, old, new):
    path = root / rel
    text = path.read_text()
    count = text.count(old)
    if count != 1:
        raise SystemExit(f"Expected one patch target in {rel}, found {count}")
    path.write_text(text.replace(old, new, 1))

replace_once(
    "settings.gradle.kts",
    """plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
""",
    ""
)

replace_once(
    "gradle/libs.versions.toml",
    'agp = "9.3.2"',
    'agp = "9.5.0"'
)
replace_once(
    "gradle/libs.versions.toml",
    'kotlin = "2.4.10"',
    'kotlin = "2.4.20"'
)

replace_once(
    "encoder/src/main/java/com/pedro/encoder/input/gl/render/RenderMode.kt",
    """enum class RenderMode {
    PREVIEW, OUTPUT, ALL
}""",
    """enum class RenderMode {
    PREVIEW, OUTPUT, ALL, STREAM_ONLY, RECORD_ONLY
}"""
)

replace_once(
    "encoder/src/main/java/com/pedro/encoder/input/gl/render/MainRender.kt",
    """  fun drawFilters(isPreview: Boolean) {
    val validFilters = filterRenders.filter {
      if (isPreview) it.renderMode != RenderMode.OUTPUT else it.renderMode != RenderMode.PREVIEW
    }
    reOrderFilters(validFilters)
    validFilters.forEach { it.draw() }
  }""",
    """  fun drawFilters(isPreview: Boolean, isRecord: Boolean = false) {
    val validFilters = filterRenders.filter {
      when {
        isPreview -> it.renderMode == RenderMode.ALL || it.renderMode == RenderMode.PREVIEW
        isRecord -> it.renderMode == RenderMode.ALL || it.renderMode == RenderMode.OUTPUT ||
          it.renderMode == RenderMode.RECORD_ONLY
        else -> it.renderMode == RenderMode.ALL || it.renderMode == RenderMode.OUTPUT ||
          it.renderMode == RenderMode.STREAM_ONLY
      }
    }
    reOrderFilters(validFilters)
    validFilters.forEach { it.draw() }
  }"""
)

replace_once(
    "library/src/main/java/com/pedro/library/view/GlStreamInterface.kt",
    """    if (surfaceManagerEncoder.isReady || surfaceManagerEncoderRecord.isReady || surfaceManagerPhoto.isReady) {
      mainRender.drawFilters(false)
    }
    // render VideoEncoder (stream and record)
    if (surfaceManagerEncoder.isReady && mainRender.isReady() && !limitFps) {
      val w = if (muteVideo) 0 else encoderWidth
      val h = if (muteVideo) 0 else encoderHeight
      if (surfaceManagerEncoder.makeCurrent()) {""",
    """    // Stream and recording render the same composed scene through separate filter
    // passes. STREAM_ONLY filters (CastDoo's fixed watermark) never reach MP4.
    if (surfaceManagerEncoder.isReady && mainRender.isReady() && !limitFps) {
      if (!surfaceManager.makeCurrent()) return
      mainRender.drawFilters(false, false)
      val w = if (muteVideo) 0 else encoderWidth
      val h = if (muteVideo) 0 else encoderHeight
      if (surfaceManagerEncoder.makeCurrent()) {"""
)

replace_once(
    "library/src/main/java/com/pedro/library/view/GlStreamInterface.kt",
    """    if (surfaceManagerEncoderRecord.isReady && mainRender.isReady() && !limitFps) {
      val w = if (muteVideo) 0 else encoderRecordWidth
      val h = if (muteVideo) 0 else encoderRecordHeight
      if (surfaceManagerEncoderRecord.makeCurrent()) {""",
    """    if (surfaceManagerEncoderRecord.isReady && mainRender.isReady() && !limitFps) {
      if (!surfaceManager.makeCurrent()) return
      mainRender.drawFilters(false, true)
      val w = if (muteVideo) 0 else encoderRecordWidth
      val h = if (muteVideo) 0 else encoderRecordHeight
      if (surfaceManagerEncoderRecord.makeCurrent()) {"""
)

replace_once(
    "library/src/main/java/com/pedro/library/view/GlStreamInterface.kt",
    """    if (takePhotoCallback != null && surfaceManagerPhoto.isReady && mainRender.isReady()) {
      if (surfaceManagerPhoto.makeCurrent()) {""",
    """    if (takePhotoCallback != null && surfaceManagerPhoto.isReady && mainRender.isReady()) {
      if (!surfaceManager.makeCurrent()) return
      mainRender.drawFilters(false, true)
      if (surfaceManagerPhoto.makeCurrent()) {"""
)

replace_once(
    "library/src/main/java/com/pedro/library/base/StreamBase.kt",
    """  private var differentRecordResolution = false""",
    """  private var differentRecordResolution = false
  // Allocate the isolated MP4 encoder only when recording is requested.
  private var recordEncoderPrepared = false
  private var recordEncoderStarted = false"""
)

replace_once(
    "library/src/main/java/com/pedro/library/base/StreamBase.kt",
    """    if (differentRecordResolution && !recordEncoderPrepared) {
      if (!videoEncoderRecord.prepareVideoEncoder()) {
        throw IllegalStateException("Device cannot prepare an isolated recording encoder")
      }
      recordEncoderPrepared = true
    }
    recordController.startRecord(path, listener, usedTracks)
    if (!isStreaming) startSources() else startRecordEncoder()
  }""",
    """    recordController.startRecord(path, listener, usedTracks)
    if (!isStreaming) startSources() else startRecordEncoder()
  }"""
)

replace_once(
    "library/src/main/java/com/pedro/library/base/StreamBase.kt",
    """  fun stopRecord(): Boolean {
    recordController.stopRecord()
    if (!isStreaming) {
      stopSources()
      return prepareEncoders()
    }
    return true
  }""",
    """  fun stopRecord(): Boolean {
    // Stop the isolated MP4 encoder before finalizing the muxer. The live encoder
    // remains untouched, so a live session continues without a gap.
    if (isStreaming && differentRecordResolution) stopRecordEncoder()
    recordController.stopRecord()
    if (differentRecordResolution) recordEncoderPrepared = false
    if (!isStreaming) {
      stopSources()
      return prepareEncoders()
    }
    return true
  }"""
)

replace_once(
    "library/src/main/java/com/pedro/library/base/StreamBase.kt",
    """  private fun startSources() {
    if (!glInterface.isRunning) glInterface.start()
    if (!videoSource.isRunning()) {
      videoSource.start(glInterface.surfaceTexture)
    }
    audioSource.start(getMicrophoneData)
    val startTs = TimeUtils.getCurrentTimeMicro()
    videoEncoder.start(startTs)
    if (differentRecordResolution) videoEncoderRecord.start(startTs)
    audioEncoder.start(startTs)
    glInterface.addMediaCodecSurface(videoEncoder.inputSurface)
    if (differentRecordResolution) glInterface.addMediaCodecRecordSurface(videoEncoderRecord.inputSurface)
  }""",
    """  private fun startRecordEncoder() {
    if (!differentRecordResolution || recordEncoderStarted) return
    if (!recordEncoderPrepared) {
      if (!videoEncoderRecord.prepareVideoEncoder()) {
        throw IllegalStateException("Device cannot prepare an isolated recording encoder")
      }
      recordEncoderPrepared = true
    }
    val startTs = TimeUtils.getCurrentTimeMicro()
    videoEncoderRecord.start(startTs)
    videoEncoderRecord.requestKeyframe()
    glInterface.addMediaCodecRecordSurface(videoEncoderRecord.inputSurface)
    recordEncoderStarted = true
  }

  private fun stopRecordEncoder() {
    if (recordEncoderStarted) glInterface.removeMediaCodecRecordSurface()
    if (recordEncoderPrepared) videoEncoderRecord.stop()
    recordEncoderPrepared = false
    recordEncoderStarted = false
  }

  private fun startSources() {
    if (!glInterface.isRunning) glInterface.start()
    if (!videoSource.isRunning()) {
      videoSource.start(glInterface.surfaceTexture)
    }
    audioSource.start(getMicrophoneData)
    val startTs = TimeUtils.getCurrentTimeMicro()
    videoEncoder.start(startTs)
    audioEncoder.start(startTs)
    glInterface.addMediaCodecSurface(videoEncoder.inputSurface)
    if (isRecording) startRecordEncoder()
  }"""
)

replace_once(
    "library/src/main/java/com/pedro/library/base/StreamBase.kt",
    """    glInterface.removeMediaCodecSurface()
    glInterface.removeMediaCodecRecordSurface()
    videoEncoder.stop()
    videoEncoderRecord.stop()
    audioEncoder.stop()""",
    """    glInterface.removeMediaCodecSurface()
    glInterface.removeMediaCodecRecordSurface()
    videoEncoder.stop()
    if (recordEncoderPrepared) videoEncoderRecord.stop()
    recordEncoderPrepared = false
    recordEncoderStarted = false
    audioEncoder.stop()"""
)

replace_once(
    "library/src/main/java/com/pedro/library/base/StreamBase.kt",
    """  private fun prepareEncoders(): Boolean {
    if (differentRecordResolution) {
      val result = videoEncoderRecord.prepareVideoEncoder()
      if (!result) return false
    }
    return videoEncoder.prepareVideoEncoder() && audioEncoder.prepareAudioEncoder()
  }""",
    """  private fun prepareEncoders(): Boolean {
    // The recording encoder is prepared lazily by startRecord. This keeps live-only
    // sessions compatible with devices that cannot allocate a second video encoder.
    return videoEncoder.prepareVideoEncoder() && audioEncoder.prepareAudioEncoder()
  }"""
)

replace_once(
    "library/src/main/java/com/pedro/library/base/StreamBase.kt",
    """  fun resetVideoEncoder(): Boolean {
    if (differentRecordResolution) {
      glInterface.removeMediaCodecRecordSurface()
      val result = videoEncoderRecord.reset()
      if (!result) return false
      glInterface.addMediaCodecRecordSurface(videoEncoderRecord.inputSurface)
    }
    glInterface.removeMediaCodecSurface()""",
    """  fun resetVideoEncoder(): Boolean {
    if (differentRecordResolution && recordEncoderPrepared) {
      if (recordEncoderStarted) glInterface.removeMediaCodecRecordSurface()
      val result = videoEncoderRecord.reset()
      if (!result) return false
      if (recordEncoderStarted) glInterface.addMediaCodecRecordSurface(videoEncoderRecord.inputSurface)
    }
    glInterface.removeMediaCodecSurface()"""
)

print("RootEncoder 2.8.1 patched: stream-only filter pass + recording-only encoder lifecycle.")
