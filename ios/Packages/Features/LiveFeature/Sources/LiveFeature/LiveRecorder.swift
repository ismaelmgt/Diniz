import AVFoundation
import CoreImage
import ImageIO
import LiveKit
import VideoToolbox

/// L'enregistrement du direct, fait par l'iPhone de l'artiste pendant qu'il diffuse : l'image de l'appareil (telle que
/// ses abonnés la voient, debout, 720 × 1280) et le son du micro, dans un MP4. Rien n'est installé sur le serveur : à
/// la fin, s'il le veut, le fichier est envoyé et devient une story (« Le revoir en story »).
///
/// Environ 7,5 Mo par minute : passé `maxBytes` (la limite d'une vidéo sur DINIZ), l'enregistrement s'arrête et garde
/// le début du direct.
final class LiveRecorder: NSObject, VideoRenderer, AudioRenderer, @unchecked Sendable {
    static let maxBytes: UInt64 = 290 * 1024 * 1024
    private static let size = (width: 720, height: 1280)

    let url = FileManager.default.temporaryDirectory.appendingPathComponent("direct-\(UUID().uuidString).mp4")
    private let queue = DispatchQueue(label: "app.diniz.live.recorder")
    /// Tourner et mettre à la taille, par la puce vidéo : fait dès que l'image arrive (l'appareil réutilise vite sa
    /// mémoire), sur la file de LiveKit.
    private var transfer: VTPixelTransferSession?
    private var rotator: VTPixelRotationSession?
    private var pool: CVPixelBufferPool?
    /// L'image tournée, avant sa mise à la taille (une réserve par taille d'image reçue).
    private var turnedPool: (width: Int, height: Int, pool: CVPixelBufferPool)?
    private var writer: AVAssetWriter?
    private var videoInput: AVAssetWriterInput?
    private var audioInput: AVAssetWriterInput?
    private var adaptor: AVAssetWriterInputPixelBufferAdaptor?
    private var isStarted = false
    private var isStopped = false
    private var framesSinceCheck = 0
    /// La dernière image reçue, debout : la vignette du direct en est tirée.
    private var lastFrame: CVPixelBuffer?
    private let snapshotContext = CIContext()
    /// L'horloge du son, tenue par le fil audio de LiveKit : l'heure du premier tampon, puis les échantillons reçus
    /// depuis. Un trou (le micro coupé, l'app en fond) la recale sur l'heure du tampon qui suit.
    private var audioStart: CMTime?
    private var audioSamples: Int64 = 0
    private var audioRate: Double = 0

    // MARK: - L'image

    @MainActor var isAdaptiveStreamEnabled: Bool { false }
    @MainActor var adaptiveStreamSize: CGSize { .zero }

    func render(frame: VideoFrame) {
        guard let pixels = frame.toCVPixelBuffer(), let upright = upright(pixels, rotation: frame.rotation) else { return }
        let time = CMClockGetTime(CMClockGetHostTimeClock())
        nonisolated(unsafe) let buffer = upright
        queue.async { self.appendVideo(buffer, at: time) }
    }

    /// Une copie debout, en 720 × 1280 (proportions gardées), de l'image de l'appareil.
    private func upright(_ pixels: CVPixelBuffer, rotation: VideoRotation) -> CVPixelBuffer? {
        if transfer == nil {
            var session: VTPixelTransferSession?
            VTPixelTransferSessionCreate(allocator: nil, pixelTransferSessionOut: &session)
            if let session {
                VTSessionSetProperty(session, key: kVTPixelTransferPropertyKey_ScalingMode, value: kVTScalingMode_Letterbox)
            }
            transfer = session
            var rotation: VTPixelRotationSession?
            VTPixelRotationSessionCreate(nil, &rotation)
            rotator = rotation
            let attributes: [String: Any] = [
                kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange,
                kCVPixelBufferWidthKey as String: Self.size.width,
                kCVPixelBufferHeightKey as String: Self.size.height,
                kCVPixelBufferIOSurfacePropertiesKey as String: [String: Any](),
            ]
            CVPixelBufferPoolCreate(nil, nil, attributes as CFDictionary, &pool)
        }
        guard let transfer, let pool else { return nil }
        var source = pixels
        if rotation != ._0, let rotator, let turned = turnedBuffer(for: pixels, rotation: rotation) {
            VTSessionSetProperty(rotator, key: kVTPixelRotationPropertyKey_Rotation, value: Self.rotation(rotation))
            guard VTPixelRotationSessionRotateImage(rotator, pixels, turned) == noErr else { return nil }
            source = turned
        }
        var made: CVPixelBuffer?
        CVPixelBufferPoolCreatePixelBuffer(nil, pool, &made)
        guard let output = made, VTPixelTransferSessionTransferImage(transfer, from: source, to: output) == noErr else { return nil }
        return output
    }

    private func turnedBuffer(for pixels: CVPixelBuffer, rotation: VideoRotation) -> CVPixelBuffer? {
        let (w, h) = (CVPixelBufferGetWidth(pixels), CVPixelBufferGetHeight(pixels))
        let quarter = rotation == ._90 || rotation == ._270
        let (width, height) = quarter ? (h, w) : (w, h)
        if turnedPool?.width != width || turnedPool?.height != height {
            let attributes: [String: Any] = [
                kCVPixelBufferPixelFormatTypeKey as String: CVPixelBufferGetPixelFormatType(pixels),
                kCVPixelBufferWidthKey as String: width,
                kCVPixelBufferHeightKey as String: height,
                kCVPixelBufferIOSurfacePropertiesKey as String: [String: Any](),
            ]
            var made: CVPixelBufferPool?
            CVPixelBufferPoolCreate(nil, nil, attributes as CFDictionary, &made)
            turnedPool = made.map { (width, height, $0) }
        }
        guard let turnedPool else { return nil }
        var buffer: CVPixelBuffer?
        CVPixelBufferPoolCreatePixelBuffer(nil, turnedPool.pool, &buffer)
        return buffer
    }

    private func appendVideo(_ pixels: CVPixelBuffer, at time: CMTime) {
        lastFrame = pixels
        guard !isStopped else { return }
        if writer == nil { setUp() }
        guard let writer, let videoInput, let adaptor else { return }
        if !isStarted {
            guard writer.startWriting() else { return }
            writer.startSession(atSourceTime: time)
            isStarted = true
        }
        guard writer.status == .writing, videoInput.isReadyForMoreMediaData else { return }
        adaptor.append(pixels, withPresentationTime: time)
        framesSinceCheck += 1
        if framesSinceCheck >= 60 {
            framesSinceCheck = 0
            let written = (try? FileManager.default.attributesOfItem(atPath: url.path)[.size] as? UInt64) ?? 0
            if written >= Self.maxBytes { isStopped = true }
        }
    }

    private static func rotation(_ rotation: VideoRotation) -> CFString {
        switch rotation {
        case ._0: kVTRotation_0
        case ._90: kVTRotation_CW90
        case ._180: kVTRotation_180
        case ._270: kVTRotation_CCW90
        }
    }

    // MARK: - Le son

    func render(pcmBuffer: AVAudioPCMBuffer) {
        let time = audioTime(for: pcmBuffer)
        guard let sample = Self.sample(pcmBuffer, at: time) else { return }
        nonisolated(unsafe) let buffer = sample
        queue.async { self.appendAudio(buffer) }
    }

    /// L'heure d'un tampon : celle du premier, plus la durée des échantillons déjà reçus (sans le flottement de
    /// l'horloge de l'iPhone d'un tampon à l'autre).
    private func audioTime(for buffer: AVAudioPCMBuffer) -> CMTime {
        let now = CMClockGetTime(CMClockGetHostTimeClock())
        let rate = buffer.format.sampleRate
        defer { audioSamples += Int64(buffer.frameLength) }
        if let audioStart, rate == audioRate {
            let time = CMTimeAdd(audioStart, CMTime(value: audioSamples, timescale: CMTimeScale(rate)))
            // Plus d'un quart de seconde de retard sur l'horloge : des tampons ne sont pas venus, on repart d'ici.
            if CMTimeGetSeconds(CMTimeSubtract(now, time)) < 0.25 { return time }
        }
        audioStart = now
        audioSamples = 0
        audioRate = rate
        return now
    }

    private func appendAudio(_ sample: CMSampleBuffer) {
        // Le son attend la première image : le fichier commence avec elle.
        guard !isStopped, isStarted, let writer, writer.status == .writing, let audioInput,
              audioInput.isReadyForMoreMediaData else { return }
        audioInput.append(sample)
    }

    private static func sample(_ buffer: AVAudioPCMBuffer, at time: CMTime) -> CMSampleBuffer? {
        var description: CMAudioFormatDescription?
        guard CMAudioFormatDescriptionCreate(
            allocator: nil, asbd: buffer.format.streamDescription, layoutSize: 0, layout: nil, magicCookieSize: 0,
            magicCookie: nil, extensions: nil, formatDescriptionOut: &description
        ) == noErr, let description else { return nil }
        var timing = CMSampleTimingInfo(
            duration: CMTime(value: 1, timescale: CMTimeScale(buffer.format.sampleRate)),
            presentationTimeStamp: time, decodeTimeStamp: .invalid
        )
        var sample: CMSampleBuffer?
        guard CMSampleBufferCreate(
            allocator: nil, dataBuffer: nil, dataReady: false, makeDataReadyCallback: nil, refcon: nil,
            formatDescription: description, sampleCount: CMItemCount(buffer.frameLength), sampleTimingEntryCount: 1,
            sampleTimingArray: &timing, sampleSizeEntryCount: 0, sampleSizeArray: nil, sampleBufferOut: &sample
        ) == noErr, let sample else { return nil }
        guard CMSampleBufferSetDataBufferFromAudioBufferList(
            sample, blockBufferAllocator: nil, blockBufferMemoryAllocator: nil, flags: 0, bufferList: buffer.audioBufferList
        ) == noErr else { return nil }
        return sample
    }

    // MARK: - Le fichier

    private func setUp() {
        guard let writer = try? AVAssetWriter(outputURL: url, fileType: .mp4) else {
            isStopped = true
            return
        }
        writer.shouldOptimizeForNetworkUse = true
        let video = AVAssetWriterInput(mediaType: .video, outputSettings: [
            AVVideoCodecKey: AVVideoCodecType.h264,
            AVVideoWidthKey: Self.size.width,
            AVVideoHeightKey: Self.size.height,
            AVVideoCompressionPropertiesKey: [
                AVVideoAverageBitRateKey: 1_000_000,
                AVVideoExpectedSourceFrameRateKey: 30,
                AVVideoMaxKeyFrameIntervalKey: 60,
            ],
        ])
        video.expectsMediaDataInRealTime = true
        let audio = AVAssetWriterInput(mediaType: .audio, outputSettings: [
            AVFormatIDKey: kAudioFormatMPEG4AAC,
            AVNumberOfChannelsKey: 1,
            AVSampleRateKey: 48_000,
            AVEncoderBitRateKey: 64_000,
        ])
        audio.expectsMediaDataInRealTime = true
        guard writer.canAdd(video), writer.canAdd(audio) else {
            isStopped = true
            return
        }
        writer.add(video)
        writer.add(audio)
        adaptor = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: video, sourcePixelBufferAttributes: [
            kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange,
            kCVPixelBufferWidthKey as String: Self.size.width,
            kCVPixelBufferHeightKey as String: Self.size.height,
        ])
        self.writer = writer
        videoInput = video
        audioInput = audio
    }

    /// La dernière image du direct en petit JPEG (270 × 480), pour sa vignette ; `nil` avant la première image.
    func snapshot() async -> Data? {
        await withCheckedContinuation { (done: CheckedContinuation<Data?, Never>) in
            queue.async {
                guard let frame = self.lastFrame else { return done.resume(returning: nil) }
                let image = CIImage(cvPixelBuffer: frame).transformed(by: CGAffineTransform(scaleX: 0.375, y: 0.375))
                let space = CGColorSpace(name: CGColorSpace.sRGB) ?? CGColorSpaceCreateDeviceRGB()
                let options = [CIImageRepresentationOption(rawValue: kCGImageDestinationLossyCompressionQuality as String): 0.6]
                done.resume(returning: self.snapshotContext.jpegRepresentation(of: image, colorSpace: space, options: options))
            }
        }
    }

    /// Arrête l'enregistrement ; rend le fichier, ou `nil` si rien n'a été enregistré.
    func finish() async -> URL? {
        await withCheckedContinuation { (done: CheckedContinuation<URL?, Never>) in
            queue.async {
                self.isStopped = true
                guard self.isStarted, let writer = self.writer, writer.status == .writing else {
                    done.resume(returning: nil)
                    return
                }
                self.videoInput?.markAsFinished()
                self.audioInput?.markAsFinished()
                writer.finishWriting {
                    done.resume(returning: self.writer?.status == .completed ? self.url : nil)
                }
            }
        }
    }

    /// L'artiste ne garde pas l'enregistrement : il quitte l'iPhone.
    func discard() {
        try? FileManager.default.removeItem(at: url)
    }
}
