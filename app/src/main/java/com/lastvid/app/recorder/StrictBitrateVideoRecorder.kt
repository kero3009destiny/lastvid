package com.lastvid.app.recorder

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.Surface
import androidx.camera.core.CameraInfo
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.impl.ConstantObservable
import androidx.camera.core.impl.Observable
import androidx.camera.core.impl.Timebase
import androidx.camera.video.MediaSpec
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapabilities
import androidx.camera.video.VideoOutput
import com.lastvid.app.model.RecordedVideoInfo
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@SuppressLint("RestrictedApi")
class StrictBitrateVideoRecorder(
    private val outputFile: File,
    qualitySelector: QualitySelector,
    private val resolutionLabel: String,
    private val targetBitrateBps: Int,
    private val fps: Int,
    private val muted: Boolean,
    private val durationLimitMillis: Long,
    private val callbackExecutor: Executor,
    private val callbacks: Callbacks
) : VideoOutput {

    interface Callbacks {
        fun onStarted(modeLabel: String, configuredBitrateBps: Int, width: Int, height: Int)
        fun onProgress(elapsedSec: Long, bytesWritten: Long, measuredBitrateBps: Long)
        fun onFinalized(video: RecordedVideoInfo)
        fun onError(message: String)
    }

    private val mediaSpec: MediaSpec = MediaSpec.builder()
        .setOutputFormat(MediaSpec.OUTPUT_FORMAT_MPEG_4)
        .configureVideo { video ->
            video.setQualitySelector(qualitySelector)
        }
        .build()

    private val workerExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "LastVid-EncInit").apply { isDaemon = true }
    }
    private val stopExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "LastVid-EncStop").apply { isDaemon = true }
    }

    private val started = AtomicBoolean(false)
    private val stopRequested = AtomicBoolean(false)
    private val aborted = AtomicBoolean(false)
    private val finalizedOrErrored = AtomicBoolean(false)

    private val muxerLock = Any()
    private var muxer: MediaMuxer? = null
    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    @Volatile
    private var muxerStarted = false
    @Volatile
    private var firstVideoFrameWritten = false
    @Volatile
    private var orientationHint = 0

    private var videoCodec: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var audioCodec: MediaCodec? = null
    private var audioRecord: AudioRecord? = null

    private var videoDrainThread: Thread? = null
    private var audioCaptureThread: Thread? = null
    private var audioDrainThread: Thread? = null

    private var bitrateController = ClosedLoopBitrateController(targetBitrateBps.coerceAtLeast(32_000))
    private var configuredBitrateBps = targetBitrateBps
    private var actualWidth = 0
    private var actualHeight = 0

    @Volatile
    private var totalMuxedBytes = 0L
    @Volatile
    private var lastElapsedSeconds = 0L

    override fun getMediaSpec(): Observable<MediaSpec> = ConstantObservable.withValue(mediaSpec)

    override fun getMediaCapabilities(cameraInfo: CameraInfo): VideoCapabilities {
        return Recorder.getVideoCapabilities(cameraInfo)
    }

    override fun onSurfaceRequested(request: SurfaceRequest) {
        onSurfaceRequested(request, Timebase.UPTIME)
    }

    override fun onSurfaceRequested(request: SurfaceRequest, timebase: Timebase) {
        if (!started.compareAndSet(false, true) || stopRequested.get() || aborted.get()) {
            request.willNotProvideSurface()
            return
        }

        request.setTransformationInfoListener(workerExecutor) { info ->
            orientationHint = info.rotationDegrees
        }

        workerExecutor.execute {
            try {
                startPipeline(request)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start recording pipeline", e)
                runCatching { request.willNotProvideSurface() }
                notifyError("Encoder start failed: ${e.message ?: e.javaClass.simpleName}")
                abort()
            }
        }
    }

    private fun startPipeline(request: SurfaceRequest) {
        val width = request.resolution.width
        val height = request.resolution.height
        actualWidth = width
        actualHeight = height

        val bpp = EncoderConfigPlanner.bitsPerPixelPerFrame(width, height, fps, targetBitrateBps.toLong())
        val selected = selectBestAvcEncoder(width, height, bpp)
        val caps = selected?.codecInfo?.getCapabilitiesForType(VIDEO_MIME)?.videoCapabilities
        val clampedBitrate = if (caps != null) {
            caps.bitrateRange.clamp(targetBitrateBps)
        } else {
            targetBitrateBps.coerceAtLeast(32_000)
        }
        configuredBitrateBps = clampedBitrate
        bitrateController = ClosedLoopBitrateController(clampedBitrate)

        val encoderCaps = selected?.codecInfo?.getCapabilitiesForType(VIDEO_MIME)?.encoderCapabilities
        val supportsCbr = encoderCaps?.isBitrateModeSupported(EncoderConfigPlanner.MODE_CBR) ?: true
        val supportsCbrFd = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            encoderCaps?.isBitrateModeSupported(EncoderConfigPlanner.MODE_CBR_FD) ?: false
        } else {
            false
        }

        val desiredMode = EncoderConfigPlanner.chooseBitrateMode(
            supportsCbr = supportsCbr,
            supportsCbrFd = supportsCbrFd,
            bpp = bpp,
            apiLevel = Build.VERSION.SDK_INT
        )
        val iFrameIntervalSec = EncoderConfigPlanner.chooseIFrameIntervalSeconds(
            width = width,
            height = height,
            fps = fps,
            targetBitrateBps = clampedBitrate
        )

        val codec = if (selected != null) {
            MediaCodec.createByCodecName(selected.codecInfo.name)
        } else {
            MediaCodec.createEncoderByType(VIDEO_MIME)
        }

        val activeMode = configureVideoCodecWithFallback(
            codec = codec,
            width = width,
            height = height,
            bitrateBps = clampedBitrate,
            fps = fps,
            iFrameIntervalSec = iFrameIntervalSec,
            desiredMode = desiredMode
        )

        val surface = codec.createInputSurface()
        codec.start()

        videoCodec = codec
        inputSurface = surface

        Log.i(
            TAG,
            "Video encoder=${codec.name} ${width}x${height}@${fps}fps " +
                "mode=${EncoderConfigPlanner.bitrateModeLabel(activeMode)} " +
                "bitrate=${clampedBitrate}bps iFrame=${iFrameIntervalSec}s bpp=${"%.4f".format(bpp)}"
        )

        outputFile.parentFile?.mkdirs()
        muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        if (!muted) {
            setupAudioPipeline()
        }

        request.provideSurface(surface, workerExecutor) { result ->
            Log.d(TAG, "SurfaceRequest completed: resultCode=${result.resultCode}")
        }

        videoDrainThread = Thread({ drainVideoLoop() }, "LastVid-VideoDrain").apply {
            isDaemon = true
            start()
        }

        if (!muted && audioCodec != null && audioRecord != null) {
            audioDrainThread = Thread({ drainAudioLoop() }, "LastVid-AudioDrain").apply {
                isDaemon = true
                start()
            }
            audioCaptureThread = Thread({ captureAudioLoop() }, "LastVid-AudioCap").apply {
                isDaemon = true
                start()
            }
        }

        val modeLabel = EncoderConfigPlanner.bitrateModeLabel(activeMode)
        callbackExecutor.execute {
            if (!aborted.get()) {
                callbacks.onStarted(modeLabel, clampedBitrate, width, height)
            }
        }
    }

    private fun configureVideoCodecWithFallback(
        codec: MediaCodec,
        width: Int,
        height: Int,
        bitrateBps: Int,
        fps: Int,
        iFrameIntervalSec: Int,
        desiredMode: Int
    ): Int {
        val candidateModes = buildList {
            add(desiredMode)
            if (desiredMode == EncoderConfigPlanner.MODE_CBR_FD) {
                add(EncoderConfigPlanner.MODE_CBR)
            }
            if (!contains(EncoderConfigPlanner.MODE_VBR)) {
                add(EncoderConfigPlanner.MODE_VBR)
            }
        }

        var lastError: Exception? = null
        for (mode in candidateModes) {
            val format = MediaFormat.createVideoFormat(VIDEO_MIME, width, height).apply {
                setInteger(
                    MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
                )
                setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
                setInteger(MediaFormat.KEY_BITRATE_MODE, mode)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, iFrameIntervalSec)
            }
            try {
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                return mode
            } catch (e: Exception) {
                Log.w(TAG, "Video codec configure failed for mode=${EncoderConfigPlanner.bitrateModeLabel(mode)}", e)
                lastError = e
                runCatching { codec.reset() }
            }
        }

        // Final fallback without KEY_BITRATE_MODE
        val plainFormat = MediaFormat.createVideoFormat(VIDEO_MIME, width, height).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
            )
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, iFrameIntervalSec)
        }
        try {
            codec.configure(plainFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            return EncoderConfigPlanner.MODE_VBR
        } catch (e: Exception) {
            throw lastError ?: e
        }
    }

    @SuppressLint("MissingPermission")
    private fun setupAudioPipeline() {
        val minBufSize = AudioRecord.getMinBufferSize(
            AUDIO_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBufSize <= 0) {
            throw IllegalStateException("AudioRecord minBufferSize invalid: $minBufSize")
        }
        val bufferSize = maxOf(minBufSize * 2, AUDIO_READ_CHUNK_BYTES * 2)

        val record = AudioRecord(
            MediaRecorder.AudioSource.CAMCORDER,
            AUDIO_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize
        )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw IllegalStateException("AudioRecord failed to initialize")
        }

        val format = MediaFormat.createAudioFormat(AUDIO_MIME, AUDIO_SAMPLE_RATE, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_BITRATE_BPS)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, bufferSize)
        }

        val codec = MediaCodec.createEncoderByType(AUDIO_MIME)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        record.startRecording()

        audioCodec = codec
        audioRecord = record
    }

    private fun drainVideoLoop() {
        val codec = videoCodec ?: return
        val bufferInfo = MediaCodec.BufferInfo()
        var videoBasePtsUs = -1L
        var lastVideoPtsUs = -1L
        var lastProgressDispatchMs = 0L
        var idleTimeoutsAfterStop = 0
        val durationLimitUs = durationLimitMillis * 1_000L

        while (!aborted.get()) {
            val index = try {
                codec.dequeueOutputBuffer(bufferInfo, DRAIN_TIMEOUT_US)
            } catch (e: Exception) {
                Log.w(TAG, "Video dequeueOutputBuffer stopped: ${e.message}")
                break
            }

            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (stopRequested.get()) {
                        idleTimeoutsAfterStop++
                        if (idleTimeoutsAfterStop >= MAX_IDLE_TIMEOUTS_ON_STOP) break
                    }
                }

                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        val m = muxer ?: return
                        if (videoTrackIndex < 0) {
                            videoTrackIndex = m.addTrack(codec.outputFormat)
                            maybeStartMuxerLocked()
                        }
                    }
                }

                index >= 0 -> {
                    idleTimeoutsAfterStop = 0
                    val outputBuffer = codec.getOutputBuffer(index)
                    val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    val isKeyFrame = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0

                    if (!isConfig && outputBuffer != null && bufferInfo.size > 0 && muxerStarted) {
                        if (!firstVideoFrameWritten) {
                            if (isKeyFrame) {
                                videoBasePtsUs = bufferInfo.presentationTimeUs
                                firstVideoFrameWritten = true
                            }
                        }

                        if (firstVideoFrameWritten) {
                            val rawPtsUs = (bufferInfo.presentationTimeUs - videoBasePtsUs).coerceAtLeast(0L)
                            val ptsUs = if (lastVideoPtsUs >= 0L && rawPtsUs <= lastVideoPtsUs) {
                                lastVideoPtsUs + 1L
                            } else {
                                rawPtsUs
                            }
                            lastVideoPtsUs = ptsUs
                            bufferInfo.presentationTimeUs = ptsUs

                            outputBuffer.position(bufferInfo.offset)
                            outputBuffer.limit(bufferInfo.offset + bufferInfo.size)

                            synchronized(muxerLock) {
                                val m = muxer
                                if (muxerStarted && m != null && videoTrackIndex >= 0) {
                                    m.writeSampleData(videoTrackIndex, outputBuffer, bufferInfo)
                                    totalMuxedBytes += bufferInfo.size
                                }
                            }

                            val newBitrate = bitrateController.onFrameEncoded(bufferInfo.size, ptsUs)
                            if (newBitrate != null && !stopRequested.get()) {
                                Log.i(
                                    TAG,
                                    "Closed-loop adjust video bitrate -> ${newBitrate}bps " +
                                        "(avg=${bitrateController.averageBitrateBps()}bps, target=${configuredBitrateBps}bps)"
                                )
                                runCatching {
                                    codec.setParameters(Bundle().apply {
                                        putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, newBitrate)
                                    })
                                }
                            }

                            val elapsedSec = ptsUs / 1_000_000L
                            lastElapsedSeconds = elapsedSec
                            val nowMs = System.currentTimeMillis()
                            if (nowMs - lastProgressDispatchMs >= PROGRESS_INTERVAL_MS) {
                                lastProgressDispatchMs = nowMs
                                val bytesSnap = totalMuxedBytes
                                val avgBps = bitrateController.averageBitrateBps()
                                callbackExecutor.execute {
                                    if (!aborted.get() && !stopRequested.get()) {
                                        callbacks.onProgress(elapsedSec, bytesSnap, avgBps)
                                    }
                                }
                            }

                            if (ptsUs >= durationLimitUs && !stopRequested.get()) {
                                stop()
                                codec.releaseOutputBuffer(index, false)
                                break
                            }
                        }
                    }

                    codec.releaseOutputBuffer(index, false)
                    if (isEos) break
                }
            }
        }
    }

    private fun captureAudioLoop() {
        val record = audioRecord ?: return
        val codec = audioCodec ?: return
        val pcmBuffer = ByteArray(AUDIO_READ_CHUNK_BYTES)
        var samplesFed = 0L

        while (!stopRequested.get() && !aborted.get()) {
            val read = try {
                record.read(pcmBuffer, 0, pcmBuffer.size)
            } catch (e: Exception) {
                Log.w(TAG, "AudioRecord read failed: ${e.message}")
                break
            }
            if (read <= 0 || !firstVideoFrameWritten) {
                continue
            }

            val inputIndex = try {
                codec.dequeueInputBuffer(DRAIN_TIMEOUT_US)
            } catch (e: Exception) {
                Log.w(TAG, "Audio dequeueInputBuffer failed: ${e.message}")
                break
            }
            if (inputIndex >= 0) {
                val inputBuffer = codec.getInputBuffer(inputIndex) ?: continue
                inputBuffer.clear()
                val copyLen = minOf(read, inputBuffer.remaining())
                inputBuffer.put(pcmBuffer, 0, copyLen)
                val ptsUs = (samplesFed * 1_000_000L) / AUDIO_SAMPLE_RATE.toLong()
                samplesFed += (copyLen / 2L) // 16-bit mono = 2 bytes per sample
                runCatching {
                    codec.queueInputBuffer(inputIndex, 0, copyLen, ptsUs, 0)
                }
            }
        }

        // Signal EOS to AAC encoder
        if (!aborted.get()) {
            val eosIndex = runCatching { codec.dequeueInputBuffer(DRAIN_TIMEOUT_US) }.getOrDefault(-1)
            if (eosIndex >= 0) {
                val eosPtsUs = (samplesFed * 1_000_000L) / AUDIO_SAMPLE_RATE.toLong()
                runCatching {
                    codec.queueInputBuffer(
                        eosIndex,
                        0,
                        0,
                        eosPtsUs,
                        MediaCodec.BUFFER_FLAG_END_OF_STREAM
                    )
                }
            }
        }
    }

    private fun drainAudioLoop() {
        val codec = audioCodec ?: return
        val bufferInfo = MediaCodec.BufferInfo()
        var lastAudioPtsUs = -1L
        var idleTimeoutsAfterStop = 0

        while (!aborted.get()) {
            val index = try {
                codec.dequeueOutputBuffer(bufferInfo, DRAIN_TIMEOUT_US)
            } catch (e: Exception) {
                Log.w(TAG, "Audio dequeueOutputBuffer stopped: ${e.message}")
                break
            }

            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (stopRequested.get()) {
                        idleTimeoutsAfterStop++
                        if (idleTimeoutsAfterStop >= MAX_IDLE_TIMEOUTS_ON_STOP) break
                    }
                }

                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        val m = muxer ?: return
                        if (audioTrackIndex < 0) {
                            audioTrackIndex = m.addTrack(codec.outputFormat)
                            maybeStartMuxerLocked()
                        }
                    }
                }

                index >= 0 -> {
                    idleTimeoutsAfterStop = 0
                    val outputBuffer = codec.getOutputBuffer(index)
                    val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0

                    if (!isConfig && outputBuffer != null && bufferInfo.size > 0 && muxerStarted && firstVideoFrameWritten) {
                        val rawPtsUs = bufferInfo.presentationTimeUs.coerceAtLeast(0L)
                        val ptsUs = if (lastAudioPtsUs >= 0L && rawPtsUs <= lastAudioPtsUs) {
                            lastAudioPtsUs + 1L
                        } else {
                            rawPtsUs
                        }
                        lastAudioPtsUs = ptsUs
                        bufferInfo.presentationTimeUs = ptsUs

                        outputBuffer.position(bufferInfo.offset)
                        outputBuffer.limit(bufferInfo.offset + bufferInfo.size)

                        synchronized(muxerLock) {
                            val m = muxer
                            if (muxerStarted && m != null && audioTrackIndex >= 0) {
                                m.writeSampleData(audioTrackIndex, outputBuffer, bufferInfo)
                                totalMuxedBytes += bufferInfo.size
                            }
                        }
                    }

                    codec.releaseOutputBuffer(index, false)
                    if (isEos) break
                }
            }
        }
    }

    private fun maybeStartMuxerLocked() {
        val m = muxer ?: return
        val allTracksReady = videoTrackIndex >= 0 && (muted || audioTrackIndex >= 0)
        if (!muxerStarted && allTracksReady) {
            m.setOrientationHint(orientationHint)
            m.start()
            muxerStarted = true
            runCatching {
                videoCodec?.setParameters(Bundle().apply {
                    putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
                })
            }
        }
    }

    fun stop() {
        if (!stopRequested.compareAndSet(false, true)) return
        stopExecutor.execute {
            teardown(isAbort = false)
        }
    }

    fun abort() {
        aborted.set(true)
        stopRequested.set(true)
        stopExecutor.execute {
            teardown(isAbort = true)
        }
    }

    private fun teardown(isAbort: Boolean) {
        try {
            // 1. Stop AudioRecord to unblock captureAudioLoop()
            runCatching { audioRecord?.stop() }
            runCatching { audioCaptureThread?.join(2_000L) }
            runCatching { audioDrainThread?.join(2_000L) }

            // 2. Signal video EOS and wait for video drain loop
            runCatching { videoCodec?.signalEndOfInputStream() }
            runCatching { videoDrainThread?.join(3_000L) }

            // 3. Finalize muxer
            val wasMuxerStarted: Boolean
            synchronized(muxerLock) {
                wasMuxerStarted = muxerStarted
                if (muxerStarted) {
                    runCatching { muxer?.stop() }
                        .onFailure { Log.w(TAG, "Muxer stop error", it) }
                    muxerStarted = false
                }
                runCatching { muxer?.release() }
                muxer = null
            }

            // 4. Release codecs, audio recorder, and surface
            runCatching { videoCodec?.stop() }
            runCatching { videoCodec?.release() }
            videoCodec = null

            runCatching { audioCodec?.stop() }
            runCatching { audioCodec?.release() }
            audioCodec = null

            runCatching { audioRecord?.release() }
            audioRecord = null

            runCatching { inputSurface?.release() }
            inputSurface = null

            if (isAbort) {
                if (outputFile.exists()) {
                    runCatching { outputFile.delete() }
                }
                return
            }

            if (wasMuxerStarted && outputFile.exists() && outputFile.length() > 0L) {
                val info = RecordedVideoInfo(
                    filePath = outputFile.absolutePath,
                    fileName = outputFile.name,
                    sizeBytes = outputFile.length(),
                    durationSeconds = lastElapsedSeconds.coerceAtLeast(0L),
                    resolutionLabel = if (actualWidth > 0 && actualHeight > 0) {
                        "${actualWidth}x${actualHeight}"
                    } else {
                        resolutionLabel
                    },
                    fps = fps,
                    muted = muted,
                    targetBitrateBps = configuredBitrateBps.toLong()
                )
                if (finalizedOrErrored.compareAndSet(false, true)) {
                    callbackExecutor.execute { callbacks.onFinalized(info) }
                }
            } else {
                notifyError("Recording produced an empty file.")
            }
        } finally {
            workerExecutor.shutdown()
            stopExecutor.shutdown()
        }
    }

    private fun notifyError(message: String) {
        if (!aborted.get() && finalizedOrErrored.compareAndSet(false, true)) {
            callbackExecutor.execute { callbacks.onError(message) }
        }
    }

    private data class EncoderCandidate(
        val codecInfo: MediaCodecInfo,
        val score: Int
    )

    private fun selectBestAvcEncoder(width: Int, height: Int, bpp: Double): EncoderCandidate? {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        val wantCbrFd = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && bpp < 0.04
        var best: EncoderCandidate? = null

        for (info in list.codecInfos) {
            if (!info.isEncoder) continue
            val supportsAvc = info.supportedTypes.any { it.equals(VIDEO_MIME, ignoreCase = true) }
            if (!supportsAvc) continue

            val caps = runCatching { info.getCapabilitiesForType(VIDEO_MIME) }.getOrNull() ?: continue
            val supportsSurface = caps.colorFormats.any {
                it == MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
            }
            if (!supportsSurface) continue

            val videoCaps = caps.videoCapabilities ?: continue
            if (!videoCaps.isSizeSupported(width, height)) continue

            val encoderCaps = caps.encoderCapabilities
            val supportsCbr = encoderCaps?.isBitrateModeSupported(EncoderConfigPlanner.MODE_CBR) == true
            val supportsCbrFd = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                encoderCaps?.isBitrateModeSupported(EncoderConfigPlanner.MODE_CBR_FD) == true
            } else {
                false
            }
            val isHw = !isSoftwareOnly(info)

            var score = 0
            if (isHw) score += 100
            if (supportsCbr) score += 50
            if (wantCbrFd && supportsCbrFd) score += 25

            if (best == null || score > best.score) {
                best = EncoderCandidate(info, score)
            }
        }
        return best
    }

    private fun isSoftwareOnly(info: MediaCodecInfo): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            info.isSoftwareOnly
        } else {
            val lower = info.name.lowercase()
            lower.startsWith("omx.google.") || lower.startsWith("c2.android.")
        }
    }

    private companion object {
        const val TAG = "StrictBitrateRecorder"
        const val VIDEO_MIME = MediaFormat.MIMETYPE_VIDEO_AVC
        const val AUDIO_MIME = MediaFormat.MIMETYPE_AUDIO_AAC
        const val AUDIO_SAMPLE_RATE = 44_100
        const val AUDIO_BITRATE_BPS = 128_000
        const val AUDIO_READ_CHUNK_BYTES = 4_096
        const val DRAIN_TIMEOUT_US = 10_000L
        const val MAX_IDLE_TIMEOUTS_ON_STOP = 25
        const val PROGRESS_INTERVAL_MS = 500L
    }
}
