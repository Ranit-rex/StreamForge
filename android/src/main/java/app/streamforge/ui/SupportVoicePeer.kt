package app.streamforge.ui

import android.content.Context
import android.media.AudioManager
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule

/**
 * Lightweight one-to-one support audio peer. Signaling is supplied by the
 * authenticated Admin API; audio media is peer-to-peer via WebRTC.
 */
internal class SupportVoicePeer(
    context: Context,
    private val onIceCandidate: (IceCandidate) -> Unit,
    private val onState: (String) -> Unit
) {
    private val app = context.applicationContext
    private val audioManager = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var audioModule: JavaAudioDeviceModule? = null
    private var factory: PeerConnectionFactory? = null
    private var source: AudioSource? = null
    private var track: AudioTrack? = null
    private var peer: PeerConnection? = null
    private var previousAudioMode = AudioManager.MODE_NORMAL
    private var previousSpeaker = false
    @Volatile private var closed = false

    @Synchronized
    private fun prepare() {
        check(!closed) { "Call has ended." }
        if (peer != null) return
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(app).createInitializationOptions()
        )
        audioModule = JavaAudioDeviceModule.builder(app).createAudioDeviceModule()
        factory = PeerConnectionFactory.builder().setAudioDeviceModule(audioModule).createPeerConnectionFactory()
        source = factory!!.createAudioSource(MediaConstraints())
        track = factory!!.createAudioTrack("castdoo-support-mic", source)
        track?.setEnabled(true)
        previousAudioMode = audioManager.mode
        previousSpeaker = audioManager.isSpeakerphoneOn
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        audioManager.isSpeakerphoneOn = true
        val ice = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer()
        )
        val config = PeerConnection.RTCConfiguration(ice).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            iceTransportsType = PeerConnection.IceTransportsType.ALL
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
        }
        peer = factory!!.createPeerConnection(config, observer()) ?: throw IllegalStateException("Could not create voice connection.")
        if (peer?.addTrack(track, listOf("castdoo-support-audio")) == null) {
            throw IllegalStateException("Could not attach the microphone.")
        }
        onState("Microphone ready · connecting audio")
    }

    fun createOffer(onSdp: (String) -> Unit) {
        prepare()
        val pc = peer ?: throw IllegalStateException("Voice connection is unavailable.")
        pc.createOffer(sdpObserver("create offer", onCreate = { desc ->
            pc.setLocalDescription(sdpObserver("set offer", onSet = { onSdp(desc.description) }), desc)
        }), MediaConstraints())
    }

    fun acceptOffer(offerSdp: String, onSdp: (String) -> Unit) {
        prepare()
        val pc = peer ?: throw IllegalStateException("Voice connection is unavailable.")
        val offer = SessionDescription(SessionDescription.Type.OFFER, offerSdp)
        pc.setRemoteDescription(sdpObserver("set remote offer", onSet = {
            pc.createAnswer(sdpObserver("create answer", onCreate = { answer ->
                pc.setLocalDescription(sdpObserver("set local answer", onSet = { onSdp(answer.description) }), answer)
            }), MediaConstraints())
        }), offer)
    }

    fun setAnswer(answerSdp: String) {
        val pc = peer ?: throw IllegalStateException("Voice connection is not ready.")
        pc.setRemoteDescription(sdpObserver("set remote answer"), SessionDescription(SessionDescription.Type.ANSWER, answerSdp))
    }

    fun addRemoteCandidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int) {
        if (closed || candidate.isBlank()) return
        peer?.addIceCandidate(IceCandidate(sdpMid, sdpMLineIndex, candidate))
    }

    fun setMicEnabled(enabled: Boolean) { track?.setEnabled(enabled) }

    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        runCatching { track?.setEnabled(false) }
        runCatching { peer?.close() }
        runCatching { peer?.dispose() }
        runCatching { track?.dispose() }
        runCatching { source?.dispose() }
        runCatching { factory?.dispose() }
        runCatching { audioModule?.release() }
        peer = null; track = null; source = null; factory = null; audioModule = null
        runCatching { audioManager.isSpeakerphoneOn = previousSpeaker }
        runCatching { audioManager.mode = previousAudioMode }
        onState("Call ended")
    }

    private fun observer() = object : PeerConnection.Observer {
        override fun onSignalingChange(state: PeerConnection.SignalingState?) {}
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
            when (state) {
                PeerConnection.IceConnectionState.CONNECTED, PeerConnection.IceConnectionState.COMPLETED -> onState("Voice connected")
                PeerConnection.IceConnectionState.DISCONNECTED -> onState("Reconnecting audio…")
                PeerConnection.IceConnectionState.FAILED -> onState("Audio connection failed · check network")
                PeerConnection.IceConnectionState.CLOSED -> onState("Call ended")
                else -> onState("Connecting audio…")
            }
        }
        override fun onIceConnectionReceivingChange(receiving: Boolean) {}
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}
        override fun onIceCandidate(candidate: IceCandidate) { if (!closed) this@SupportVoicePeer.onIceCandidate(candidate) }
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
        override fun onAddStream(stream: org.webrtc.MediaStream?) {}
        override fun onRemoveStream(stream: org.webrtc.MediaStream?) {}
        override fun onDataChannel(channel: org.webrtc.DataChannel?) {}
        override fun onRenegotiationNeeded() {}
        override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out org.webrtc.MediaStream>?) {}
        override fun onTrack(transceiver: RtpTransceiver?) {}
    }

    private fun sdpObserver(
        operation: String,
        onCreate: (SessionDescription) -> Unit = {},
        onSet: () -> Unit = {}
    ) = object : SdpObserver {
        override fun onCreateSuccess(description: SessionDescription?) {
            if (!closed && description != null) onCreate(description)
            else if (description == null) onState("$operation failed · empty SDP")
        }
        override fun onSetSuccess() { if (!closed) onSet() }
        override fun onCreateFailure(error: String?) { onState("$operation failed: ${error.orEmpty()}") }
        override fun onSetFailure(error: String?) { onState("$operation failed: ${error.orEmpty()}") }
    }
}
