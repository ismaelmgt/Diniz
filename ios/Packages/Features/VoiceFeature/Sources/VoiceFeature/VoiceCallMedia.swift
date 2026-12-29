import Foundation
@preconcurrency import WebRTC
import DinizDomain

/// Le son d'un appel, de téléphone à téléphone (WebRTC) : audio seul (Opus), le direct d'abord, le relais TURN de la
/// serveur en secours. Les candidats ICE arrivés avant la description distante sont gardés jusqu'à elle.
///
/// WebRTC rappelle depuis son propre fil : chaque rappel n'en retient que des textes, puis revient sur le fil
/// principal, où vit tout l'état.
@MainActor
final class VoiceCallMedia: NSObject {
    enum Event {
        case localDescription(VoiceSignalMessage)
        case localCandidate(VoiceSignalMessage)
        /// Le son passe.
        case connected
        /// Le réseau a lâché ; ICE peut encore le retrouver.
        case interrupted
        case failed
    }

    /// Une seule fabrique pour toute l'app (elle porte le module audio, piloté par CallKit).
    private static let factory: RTCPeerConnectionFactory = {
        RTCInitializeSSL()
        return RTCPeerConnectionFactory()
    }()

    private var connection: RTCPeerConnection?
    private var audioTrack: RTCAudioTrack?
    private var hasRemoteDescription = false
    private var pendingCandidates: [RTCIceCandidate] = []
    private let onEvent: @MainActor (Event) -> Void

    init?(iceServers: [VoiceIceServer], onEvent: @escaping @MainActor (Event) -> Void) {
        self.onEvent = onEvent
        super.init()
        let configuration = RTCConfiguration()
        configuration.iceServers = iceServers.map {
            RTCIceServer(urlStrings: $0.urls, username: $0.username.isEmpty ? nil : $0.username,
                         credential: $0.credential.isEmpty ? nil : $0.credential)
        }
        configuration.iceTransportPolicy = .all
        configuration.sdpSemantics = .unifiedPlan
        configuration.bundlePolicy = .maxBundle
        configuration.rtcpMuxPolicy = .require
        // Le téléphone change de réseau (Wi-Fi → 4G) : de nouveaux candidats continuent d'arriver.
        configuration.continualGatheringPolicy = .gatherContinually
        let constraints = RTCMediaConstraints(mandatoryConstraints: nil, optionalConstraints: ["DtlsSrtpKeyAgreement": "true"])
        guard let connection = Self.factory.peerConnection(with: configuration, constraints: constraints, delegate: self) else {
            return nil
        }
        self.connection = connection
        // Annulation d'écho et réduction de bruit (le traitement de la voix d'iOS les fait aussi).
        let audioConstraints = RTCMediaConstraints(
            mandatoryConstraints: [
                "googEchoCancellation": kRTCMediaConstraintsValueTrue,
                "googNoiseSuppression": kRTCMediaConstraintsValueTrue,
                "googAutoGainControl": kRTCMediaConstraintsValueTrue,
                "googHighpassFilter": kRTCMediaConstraintsValueTrue,
            ],
            optionalConstraints: nil
        )
        let source = Self.factory.audioSource(with: audioConstraints)
        let track = Self.factory.audioTrack(with: source, trackId: "diniz-audio")
        connection.add(track, streamIds: ["diniz"])
        audioTrack = track
    }

    /// L'appelant, une fois la clé connue (`call_accepted`).
    func makeOffer() {
        guard let connection else { return }
        connection.offer(for: Self.sessionConstraints) { @Sendable [weak self] description, error in
            guard error == nil, let sdp = description?.sdp else {
                Task { @MainActor in self?.onEvent(.failed) }
                return
            }
            Task { @MainActor in self?.setLocal(RTCSessionDescription(type: .offer, sdp: sdp), as: .offer(sdp: sdp)) }
        }
    }

    /// L'appelé : l'offre de l'appelant, puis la réponse.
    func acceptOffer(_ sdp: String) {
        guard let connection, !hasRemoteDescription else { return }
        connection.setRemoteDescription(RTCSessionDescription(type: .offer, sdp: sdp)) { @Sendable [weak self] error in
            Task { @MainActor in
                guard let self else { return }
                guard error == nil else { return self.onEvent(.failed) }
                self.remoteDescriptionSet()
                self.answer()
            }
        }
    }

    /// L'appelant : la réponse de l'appelé.
    func acceptAnswer(_ sdp: String) {
        guard let connection, !hasRemoteDescription else { return }
        connection.setRemoteDescription(RTCSessionDescription(type: .answer, sdp: sdp)) { @Sendable [weak self] error in
            Task { @MainActor in
                guard let self else { return }
                guard error == nil else { return self.onEvent(.failed) }
                self.remoteDescriptionSet()
            }
        }
    }

    func addRemoteCandidate(_ sdp: String, sdpMid: String?, sdpMLineIndex: Int32) {
        let candidate = RTCIceCandidate(sdp: sdp, sdpMLineIndex: sdpMLineIndex, sdpMid: sdpMid)
        guard hasRemoteDescription else {
            pendingCandidates.append(candidate)
            return
        }
        connection?.add(candidate) { @Sendable _ in }
    }

    func setMuted(_ muted: Bool) {
        audioTrack?.isEnabled = !muted
    }

    /// Raccrocher : la connexion se ferme, le micro se libère.
    func close() {
        audioTrack?.isEnabled = false
        audioTrack = nil
        connection?.close()
        connection = nil
        pendingCandidates.removeAll()
    }

    private static var sessionConstraints: RTCMediaConstraints {
        RTCMediaConstraints(
            mandatoryConstraints: [
                kRTCMediaConstraintsOfferToReceiveAudio: kRTCMediaConstraintsValueTrue,
                kRTCMediaConstraintsOfferToReceiveVideo: kRTCMediaConstraintsValueFalse,
            ],
            optionalConstraints: nil
        )
    }

    private func answer() {
        guard let connection else { return }
        connection.answer(for: Self.sessionConstraints) { @Sendable [weak self] description, error in
            guard error == nil, let sdp = description?.sdp else {
                Task { @MainActor in self?.onEvent(.failed) }
                return
            }
            Task { @MainActor in self?.setLocal(RTCSessionDescription(type: .answer, sdp: sdp), as: .answer(sdp: sdp)) }
        }
    }

    private func setLocal(_ description: RTCSessionDescription, as message: VoiceSignalMessage) {
        guard let connection else { return }
        connection.setLocalDescription(description) { @Sendable [weak self] error in
            Task { @MainActor in
                guard let self else { return }
                self.onEvent(error == nil ? .localDescription(message) : .failed)
            }
        }
    }

    private func remoteDescriptionSet() {
        hasRemoteDescription = true
        let waiting = pendingCandidates
        pendingCandidates.removeAll()
        for candidate in waiting { connection?.add(candidate) { @Sendable _ in } }
    }

    private func localCandidate(_ message: VoiceSignalMessage) {
        guard connection != nil else { return }
        onEvent(.localCandidate(message))
    }

    private func connectionChanged(_ state: RTCPeerConnectionState) {
        guard connection != nil else { return }
        switch state {
        case .connected: onEvent(.connected)
        case .disconnected: onEvent(.interrupted)
        case .failed: onEvent(.failed)
        default: break
        }
    }
}

extension VoiceCallMedia: RTCPeerConnectionDelegate {
    nonisolated func peerConnection(_ peerConnection: RTCPeerConnection, didChange stateChanged: RTCSignalingState) {}
    nonisolated func peerConnection(_ peerConnection: RTCPeerConnection, didAdd stream: RTCMediaStream) {}
    nonisolated func peerConnection(_ peerConnection: RTCPeerConnection, didRemove stream: RTCMediaStream) {}
    nonisolated func peerConnectionShouldNegotiate(_ peerConnection: RTCPeerConnection) {}
    nonisolated func peerConnection(_ peerConnection: RTCPeerConnection, didChange newState: RTCIceConnectionState) {}
    nonisolated func peerConnection(_ peerConnection: RTCPeerConnection, didChange newState: RTCIceGatheringState) {}
    nonisolated func peerConnection(_ peerConnection: RTCPeerConnection, didRemove candidates: [RTCIceCandidate]) {}
    nonisolated func peerConnection(_ peerConnection: RTCPeerConnection, didOpen dataChannel: RTCDataChannel) {}

    nonisolated func peerConnection(_ peerConnection: RTCPeerConnection, didGenerate candidate: RTCIceCandidate) {
        let message = VoiceSignalMessage.candidate(candidate.sdp, sdpMid: candidate.sdpMid, sdpMLineIndex: candidate.sdpMLineIndex)
        Task { @MainActor [weak self] in self?.localCandidate(message) }
    }

    nonisolated func peerConnection(_ peerConnection: RTCPeerConnection, didChange newState: RTCPeerConnectionState) {
        Task { @MainActor [weak self] in self?.connectionChanged(newState) }
    }
}
