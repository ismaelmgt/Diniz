import AVFoundation
import Observation
import SwiftUI
import DinizDomain
import DinizUIKit

/// Un seul message vocal joue à la fois, d'une conversation à l'autre.
@MainActor
@Observable
final class VoicePlayer {
    static let shared = VoicePlayer()
    private(set) var playingID: String?
    private(set) var progress: Double = 0
    private var player: AVPlayer?
    private var observer: Any?

    func toggle(_ id: String, url: URL) {
        if playingID == id {
            stop()
            return
        }
        stop()
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .spokenAudio)
        let item = AVPlayerItem(url: url)
        let player = AVPlayer(playerItem: item)
        self.player = player
        playingID = id
        observer = player.addPeriodicTimeObserver(forInterval: CMTime(value: 1, timescale: 20), queue: .main) { [weak self] time in
            MainActor.assumeIsolated {
                guard let self, let duration = self.player?.currentItem?.duration.seconds, duration > 0 else { return }
                self.progress = min(1, time.seconds / duration)
                if self.progress >= 0.999 { self.stop() }
            }
        }
        player.play()
    }

    func stop() {
        player?.pause()
        if let observer { player?.removeTimeObserver(observer) }
        observer = nil
        player = nil
        playingID = nil
        progress = 0
    }
}

/// La forme d'onde d'un message vocal, mesurée sur le son lui-même (gardée une fois calculée).
@MainActor
enum VoiceWaveform {
    private static var cache: [URL: [Float]] = [:]
    nonisolated static let bars = 28

    static func load(_ url: URL) async -> [Float] {
        if let known = cache[url] { return known }
        guard let (data, _) = try? await URLSession.shared.data(from: url) else { return [] }
        let levels = await Task.detached { measure(data) }.value
        cache[url] = levels
        return levels
    }

    /// L'énergie du son en `bars` tranches, ramenée entre 0,15 et 1.
    nonisolated private static func measure(_ data: Data) -> [Float] {
        let file = FileManager.default.temporaryDirectory.appending(path: "\(UUID().uuidString).m4a")
        defer { try? FileManager.default.removeItem(at: file) }
        guard (try? data.write(to: file)) != nil,
              let audio = try? AVAudioFile(forReading: file),
              let buffer = AVAudioPCMBuffer(pcmFormat: audio.processingFormat, frameCapacity: AVAudioFrameCount(audio.length)),
              (try? audio.read(into: buffer)) != nil,
              let samples = buffer.floatChannelData?[0] else { return [] }
        let count = Int(buffer.frameLength)
        guard count >= bars else { return [] }
        let size = count / bars
        var levels: [Float] = []
        for bar in 0..<bars {
            var sum: Float = 0
            for index in bar * size ..< (bar + 1) * size { sum += samples[index] * samples[index] }
            levels.append((sum / Float(size)).squareRoot())
        }
        let loudest = max(levels.max() ?? 1, 0.0001)
        return levels.map { 0.15 + 0.85 * $0 / loudest }
    }
}

/// La bulle d'un message vocal : lecture, forme d'onde, durée.
struct VoiceBubble: View {
    let message: ChatMessage
    let theme: ChatTheme
    @State private var levels: [Float] = []
    private let player = VoicePlayer.shared

    var body: some View {
        let media = message.media.first
        let isPlaying = player.playingID == message.id
        HStack(spacing: 10) {
            Button {
                if let url = media?.url { player.toggle(message.id, url: url) }
            } label: {
                Image(systemName: isPlaying ? "pause.fill" : "play.fill")
                    .font(.system(size: 13, weight: .bold))
                    .foregroundStyle(message.isMine ? DinizPalette.textPrimary : DinizPalette.onPrimary)
                    .frame(width: 34, height: 34)
                    .background(Circle().fill(message.isMine ? DinizPalette.background : DinizPalette.textPrimary))
            }
            .buttonStyle(.plain)
            .accessibilityLabel(isPlaying ? String(localized: "Arrêter le message vocal") : String(localized: "Écouter le message vocal"))
            HStack(alignment: .center, spacing: 2) {
                ForEach(0..<VoiceWaveform.bars, id: \.self) { index in
                    let level = index < levels.count ? CGFloat(levels[index]) : 0.3
                    let played = isPlaying && Double(index) / Double(VoiceWaveform.bars) < player.progress
                    Capsule()
                        .fill((message.isMine ? theme.onMine : DinizPalette.textPrimary).opacity(played || !isPlaying ? 0.9 : 0.4))
                        .frame(width: 3, height: max(4, 24 * level))
                }
            }
            .frame(height: 26)
            .accessibilityHidden(true)
            Text(ChatFormat.duration(media?.duration ?? 0))
                .font(DinizFont.interface(DinizFontSize.body).monospacedDigit())
                .foregroundStyle(message.isMine ? theme.onMine : DinizPalette.textSecondary)
        }
        .padding(.leading, 8)
        .padding(.trailing, 14)
        .padding(.vertical, 8)
        .background(
            UnevenRoundedRectangle(
                topLeadingRadius: 22, bottomLeadingRadius: message.isMine ? 22 : 6,
                bottomTrailingRadius: message.isMine ? 6 : 22, topTrailingRadius: 22
            )
            .fill(message.isMine ? theme.mine : theme.theirs)
        )
        .task(id: media?.url) {
            if let url = media?.url { levels = await VoiceWaveform.load(url) }
        }
    }
}

/// Un message vocal enregistré, prêt à partir.
struct VoiceRecording {
    let media: MediaUpload
    let duration: TimeInterval
}

/// L'enregistrement d'un message vocal (AAC, comme les sons de l'app) : jusqu'à 2 minutes.
@MainActor
@Observable
final class VoiceRecorder {
    private(set) var isRecording = false
    private(set) var elapsed: TimeInterval = 0
    private(set) var denied = false
    private var recorder: AVAudioRecorder?
    private var ticker: Task<Void, Never>?
    private let file = FileManager.default.temporaryDirectory.appending(path: "diniz-vocal.m4a")
    static let limit: TimeInterval = 120

    func start() async {
        guard await AVAudioApplication.requestRecordPermission() else {
            denied = true
            return
        }
        denied = false
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playAndRecord, mode: .default, options: [.defaultToSpeaker])
        try? session.setActive(true)
        let settings: [String: Any] = [
            AVFormatIDKey: Int(kAudioFormatMPEG4AAC),
            AVSampleRateKey: 44_100,
            AVNumberOfChannelsKey: 1,
            AVEncoderAudioQualityKey: AVAudioQuality.high.rawValue,
        ]
        guard let recorder = try? AVAudioRecorder(url: file, settings: settings), recorder.record(forDuration: Self.limit) else { return }
        self.recorder = recorder
        isRecording = true
        elapsed = 0
        ticker = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(200))
                // Arrêté de lui-même à la limite, il ne donne plus sa durée : la dernière lue reste la bonne.
                guard let self, let recorder = self.recorder, recorder.isRecording else { return }
                self.elapsed = recorder.currentTime
            }
        }
    }

    /// Arrête et rend le fichier à envoyer ; trop court (moins d'une seconde), rien.
    func finish() -> VoiceRecording? {
        let duration = max(elapsed, recorder?.isRecording == true ? recorder?.currentTime ?? 0 : 0)
        stopRecording()
        guard duration >= 1, let data = try? Data(contentsOf: file) else { return nil }
        return VoiceRecording(media: MediaUpload(data: data, filename: "vocal.m4a"), duration: duration)
    }

    func cancel() {
        stopRecording()
        try? FileManager.default.removeItem(at: file)
    }

    private func stopRecording() {
        recorder?.stop()
        recorder = nil
        ticker?.cancel()
        ticker = nil
        isRecording = false
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }
}
