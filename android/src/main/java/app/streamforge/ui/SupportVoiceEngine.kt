package app.streamforge.ui

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.AudioTrack
import org.webrtc.IceCandidate
import org.webrtc.audio.JavaAudioDeviceModule
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread

/**
 * One-to-one support audio. Signalling is authenticated by the existing support-call
 * endpoints; media travels peer-to-peer over WebRTC and is never stored by CastDoo.
 */
class SupportVoiceEngine(
    context: Context,
    private val callId: String,
    private val token: String,
    private val adminSide: Boolean,
    private val onStatus: (String) -> Unit
) {
    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val audioManager = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val peerLock = Any()
    private val pendingRemote = ConcurrentLinkedQueue<IceCandidate>()
    private val pendingLocal = ConcurrentLinkedQueue<IceCandidate>()
    private val seenRemote = ConcurrentHashMap.newKeySet<String>()

    @Volatile private var closed = false
    @Volatile private var remoteDescriptionSet = false
    @Volatile private var adminAccepted = false
    @Volatile private var answerStarted = false
    @Volatile private var factory: PeerConnectionFactory? = null
    @Volatile private var audioModule: JavaAudioDeviceModule? = null
    @Volatile private var audioSource: org.webrtc.AudioSource? = null
    @Volatile private var localTrack: AudioTrack? = null
    @Volatile private var peer: PeerConnection? = null
    @Volatile private var speakerEnabled = true

    companion object {
        private const val API = "https://streamforge-admin-api-y6ie.onrender.com"
        @Volatile private var initialized = false
        private fun initializeWebRtc(context: Context) {
            if (initialized) return
            synchronized(SupportVoiceEngine::class.java) {
                if (!initialized) {
                    PeerConnectionFactory.initialize(
                        PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions()
                    )
                    initialized = true
                }
            }
        }
    }

    fun start() {
        thread(name = "castdoo-support-voice-start") {
            try {
                publish("Preparing secure audio…")
                initializeWebRtc(app)
                audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                audioManager.isSpeakerphoneOn = true
                audioModule = JavaAudioDeviceModule.builder(app).createAudioDeviceModule()
                factory = PeerConnectionFactory.builder().setAudioDeviceModule(audioModule).createPeerConnectionFactory()
                val constraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
                }
                audioSource = factory?.createAudioSource(constraints)
                localTrack = audioSource?.let { factory?.createAudioTrack("castdoo-support-audio", it) }
                val currentFactory = factory ?: throw IllegalStateException("Audio engine unavailable")
                val servers = fetchIceServersAndPublish()
                val config = PeerConnection.RTCConfiguration(servers).apply {
                    sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                    continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
                    iceTransportsType = PeerConnection.IceTransportsType.ALL
                    bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
                    rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
                }
                peer = currentFactory.createPeerConnection(config, observer())
                    ?: throw IllegalStateException("Could not create audio connection")
                val track = localTrack ?: throw IllegalStateException("Microphone track unavailable")
                track.setEnabled(true)
                if (peer?.addTrack(track, listOf("castdoo-support-audio")) == null) {
                    throw IllegalStateException("Could not attach microphone")
                }
                if (adminSide) {
                    publish("Waiting for caller audio offer…")
                } else {
                    createUserOffer()
                    publish("Calling CastDoo support…")
                }
                pollSignals()
            } catch (error: Throwable) {
                publish("Voice setup failed: " + (error.message ?: "audio error"))
                close()
            }
        }
    }

    private fun observer() = object : PeerConnection.Observer {
        override fun onSignalingChange(state: PeerConnection.SignalingState?) {}
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
            when (state) {
                PeerConnection.IceConnectionState.CONNECTED,
                PeerConnection.IceConnectionState.COMPLETED -> publish("Voice connected")
                PeerConnection.IceConnectionState.DISCONNECTED -> publish("Voice reconnecting…")
                PeerConnection.IceConnectionState.FAILED -> publish("Voice connection failed. Try again.")
                PeerConnection.IceConnectionState.CLOSED -> publish("Call ended")
                else -> if (!closed) publish("Connecting audio…")
            }
        }
        override fun onIceConnectionReceivingChange(receiving: Boolean) {}
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}
        override fun onIceCandidate(candidate: IceCandidate?) {
            if (candidate == null || closed) return
            if (adminSide && !adminAccepted) {
                pendingLocal.add(candidate)
            } else {
                sendCandidate(candidate)
            }
        }
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
        override fun onAddStream(stream: org.webrtc.MediaStream?) {}
        override fun onRemoveStream(stream: org.webrtc.MediaStream?) {}
        override fun onDataChannel(channel: org.webrtc.DataChannel?) {}
        override fun onRenegotiationNeeded() {}
        override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out org.webrtc.MediaStream>?) {
            (receiver?.track() as? AudioTrack)?.setEnabled(true)
        }
        override fun onTrack(transceiver: RtpTransceiver?) {
            (transceiver?.receiver?.track() as? AudioTrack)?.setEnabled(true)
        }
    }

    private fun fetchIceServersAndPublish(): List<PeerConnection.IceServer> {
        val fallbackJson = JSONArray().put(JSONObject().put("urls", "stun:stun.l.google.com:19302"))
        val fallback = listOf(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer())
        return try {
            val connection = (URL(CastDooChatNetwork.BASE_URL + "/api/voice/ice-servers").openConnection() as HttpURLConnection)
            val response = try {
                connection.requestMethod = "GET"
                connection.connectTimeout = 3000
                connection.readTimeout = 3000
                connection.setRequestProperty("Authorization", "Bearer $token")
                connection.setRequestProperty("Accept", "application/json")
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                if (code !in 200..299) throw IllegalStateException("ICE relay service returned $code")
                JSONObject(stream?.bufferedReader()?.use { it.readText() } ?: "{}")
            } finally { connection.disconnect() }
            val rows = response.optJSONArray("iceServers") ?: fallbackJson
            val servers = mutableListOf<PeerConnection.IceServer>()
            for (index in 0 until rows.length()) {
                val item = rows.optJSONObject(index) ?: continue
                val raw = item.opt("urls")
                val urls = when (raw) {
                    is JSONArray -> (0 until raw.length()).mapNotNull { raw.optString(it).takeIf(String::isNotBlank) }
                    is String -> listOf(raw).filter(String::isNotBlank)
                    else -> emptyList()
                }
                if (urls.isEmpty()) continue
                val builder = PeerConnection.IceServer.builder(urls)
                item.optString("username").takeIf(String::isNotBlank)?.let(builder::setUsername)
                item.optString("credential").takeIf(String::isNotBlank)?.let(builder::setPassword)
                servers.add(builder.createIceServer())
            }
            if (servers.isEmpty()) throw IllegalStateException("No usable ICE servers")
            request("/api/support/calls/$callId/ice-servers", "POST", JSONObject().put("iceServers", rows))
            publish("Secure voice relay ready")
            servers
        } catch (error: Exception) {
            publish("Using direct voice route · relay unavailable")
            runCatching { request("/api/support/calls/$callId/ice-servers", "POST", JSONObject().put("iceServers", fallbackJson)) }
            fallback
        }
    }

    private fun createUserOffer() {
        val current = peer ?: return
        current.createOffer(object : SdpAdapter() {
            override fun onCreateSuccess(description: SessionDescription?) {
                if (description == null || closed) return
                current.setLocalDescription(object : SdpAdapter() {
                    override fun onSetSuccess() {
                        thread(name = "castdoo-support-offer") {
                            runCatching {
                                request("/api/support/calls/$callId/offer", "POST", JSONObject().put("sdp", description.description))
                                publish("Waiting for CastDoo support to answer…")
                            }.onFailure { publish("Could not start call: " + (it.message ?: "network error")) }
                        }
                    }
                    override fun onSetFailure(error: String?) { publish("Could not prepare call offer: " + error.orEmpty()) }
                }, description)
            }
            override fun onCreateFailure(error: String?) { publish("Could not create call offer: " + error.orEmpty()) }
        }, MediaConstraints())
    }

    private fun createAdminAnswer(offer: String) {
        if (answerStarted || closed) return
        answerStarted = true
        val current = peer ?: return
        current.setRemoteDescription(object : SdpAdapter() {
            override fun onSetSuccess() {
                remoteDescriptionSet = true
                drainRemoteCandidates()
                current.createAnswer(object : SdpAdapter() {
                    override fun onCreateSuccess(description: SessionDescription?) {
                        if (description == null || closed) return
                        current.setLocalDescription(object : SdpAdapter() {
                            override fun onSetSuccess() {
                                thread(name = "castdoo-support-answer") {
                                    runCatching {
                                        request(
                                            "/api/admin/support/calls/$callId/answer",
                                            "POST",
                                            JSONObject().put("accept", true).put("answerSdp", description.description)
                                        )
                                        adminAccepted = true
                                        publish("Answer sent · connecting creator…")
                                        while (true) {
                                            val candidate = pendingLocal.poll() ?: break
                                            sendCandidate(candidate)
                                        }
                                    }.onFailure {
                                        publish("Could not accept live call: " + (it.message ?: "network error"))
                                        close()
                                    }
                                }
                            }
                            override fun onSetFailure(error: String?) { publish("Could not prepare call answer: " + error.orEmpty()) }
                        }, description)
                    }
                    override fun onCreateFailure(error: String?) { publish("Could not create call answer: " + error.orEmpty()) }
                }, MediaConstraints())
            }
            override fun onSetFailure(error: String?) { publish("Could not receive caller audio: " + error.orEmpty()) }
        }, SessionDescription(SessionDescription.Type.OFFER, offer))
    }

    private fun applyRemoteDescription(sdp: String) {
        if (sdp.isBlank() || remoteDescriptionSet || closed) return
        val current = peer ?: return
        current.setRemoteDescription(object : SdpAdapter() {
            override fun onSetSuccess() {
                remoteDescriptionSet = true
                drainRemoteCandidates()
                publish("Voice session negotiating…")
            }
            override fun onSetFailure(error: String?) { publish("Could not connect audio: " + error.orEmpty()) }
        }, SessionDescription(SessionDescription.Type.ANSWER, sdp))
    }

    private fun pollSignals() {
        thread(name = "castdoo-support-signal-poll") {
            while (!closed) {
                try {
                    val data = if (adminSide) {
                        request("/api/admin/support/calls/$callId")
                    } else {
                        request("/api/support/calls/$callId")
                    }
                    val status = data.optString("status")
                    if (!adminSide && status == "pending") {
                        val expiry = runCatching { java.time.Instant.parse(data.optString("expiresAt")).toEpochMilli() }.getOrNull()
                        if (expiry != null && System.currentTimeMillis() > expiry) {
                            publish("Support team is unavailable right now")
                            close()
                            return@thread
                        }
                    }
                    if (status == "declined" || status == "ended") {
                        publish(if (status == "declined") "Support call was declined" else "Call ended")
                        close()
                        return@thread
                    }
                    if (adminSide) {
                        val offer = data.optString("offerSdp")
                        if (offer.isNotBlank() && !answerStarted) createAdminAnswer(offer)
                        addCandidates(data.optJSONArray("userCandidates"))
                    } else {
                        val answer = data.optString("answerSdp")
                        if (answer.isNotBlank()) applyRemoteDescription(answer)
                        addCandidates(data.optJSONArray("adminCandidates"))
                    }
                } catch (error: Exception) {
                    val message = error.message.orEmpty()
                    if (message.contains("not found", true) || message.contains("expired", true)) {
                        publish("Support call expired")
                        close()
                        return@thread
                    }
                    if (!closed) publish("Reconnecting to support…")
                }
                try { Thread.sleep(1100L) } catch (_: InterruptedException) { return@thread }
            }
        }
    }

    private fun addCandidates(rows: JSONArray?) {
        if (rows == null) return
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val candidate = row.optString("candidate")
            val mid = row.optString("sdpMid").ifBlank { "0" }
            val line = row.optInt("sdpMLineIndex", 0)
            val key = "$candidate|$mid|$line"
            if (candidate.isBlank() || !seenRemote.add(key)) continue
            val item = IceCandidate(mid, line, candidate)
            if (remoteDescriptionSet) peer?.addIceCandidate(item) else pendingRemote.add(item)
        }
    }

    private fun drainRemoteCandidates() {
        while (true) {
            val candidate = pendingRemote.poll() ?: break
            peer?.addIceCandidate(candidate)
        }
    }

    private fun sendCandidate(candidate: IceCandidate) {
        thread(name = "castdoo-support-ice") {
            val path = if (adminSide) "/api/admin/support/calls/$callId/candidates" else "/api/support/calls/$callId/candidates"
            val payload = JSONObject()
                .put("candidate", candidate.sdp)
                .put("sdpMid", candidate.sdpMid)
                .put("sdpMLineIndex", candidate.sdpMLineIndex)
            repeat(2) { attempt ->
                if (closed) return@thread
                try { request(path, "POST", payload); return@thread }
                catch (_: Exception) { if (attempt == 0) Thread.sleep(500L) }
            }
        }
    }

    fun setMuted(muted: Boolean) {
        localTrack?.setEnabled(!muted)
    }

    fun setSpeaker(enabled: Boolean) {
        speakerEnabled = enabled
        audioManager.isSpeakerphoneOn = enabled
    }

    fun endCall() {
        thread(name = "castdoo-support-end") {
            runCatching {
                val path = if (adminSide) "/api/admin/support/calls/$callId/end" else "/api/support/calls/$callId/end"
                request(path, "POST", JSONObject())
            }
            close()
        }
    }

    fun close() {
        if (closed) return
        closed = true
        synchronized(peerLock) {
            runCatching { peer?.close() }
            runCatching { peer?.dispose() }
            peer = null
            runCatching { localTrack?.dispose() }
            localTrack = null
            runCatching { audioSource?.dispose() }
            audioSource = null
            runCatching { factory?.dispose() }
            factory = null
            runCatching { audioModule?.release() }
            audioModule = null
        }
        runCatching { audioManager.isSpeakerphoneOn = false; audioManager.mode = AudioManager.MODE_NORMAL }
    }

    private fun request(path: String, method: String = "GET", payload: JSONObject? = null): JSONObject {
        val connection = (URL(API + path).openConnection() as HttpURLConnection)
        try {
            connection.requestMethod = method
            connection.connectTimeout = 7000
            connection.readTimeout = 9000
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Accept", "application/json")
            if (payload != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val data = JSONObject(stream?.bufferedReader()?.use { it.readText() } ?: "{}")
            if (code !in 200..299) throw IllegalStateException(data.optString("error", "Support voice request failed ($code)."))
            return data
        } finally {
            connection.disconnect()
        }
    }

    private fun publish(value: String) {
        if (!closed || value == "Call ended" || value == "Support call was declined") {
            handler.post { onStatus(value) }
        }
    }

    private open class SdpAdapter : SdpObserver {
        override fun onCreateSuccess(description: SessionDescription?) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(error: String?) {}
        override fun onSetFailure(error: String?) {}
    }
}
