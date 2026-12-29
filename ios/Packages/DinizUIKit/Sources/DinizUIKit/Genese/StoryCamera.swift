import AVFoundation
import SwiftUI
import UIKit

/// L'appareil photo des stories, en plein écran : toucher prend une photo, maintenir filme (une minute au plus), le
/// flash et l'appareil avant ou arrière se choisissent en haut. Le micro n'est demandé qu'à la première vidéo ; refusé,
/// la vidéo part sans le son.
@MainActor
@Observable
final class StoryCamera {
    enum Availability: Equatable { case starting, ready, denied, unavailable }

    nonisolated static let maxSeconds = 60.0

    private(set) var availability = Availability.starting
    private(set) var isRecording = false
    /// Secondes filmées, pendant l'enregistrement.
    private(set) var recorded = 0.0
    private(set) var isFront = false
    var isFlashOn = false
    let engine = StoryCameraEngine()
    private var ticker: Task<Void, Never>?

    func start() async {
        switch AVCaptureDevice.authorizationStatus(for: .video) {
        case .authorized: break
        case .notDetermined:
            guard await AVCaptureDevice.requestAccess(for: .video) else {
                availability = .denied
                return
            }
        default:
            availability = .denied
            return
        }
        let ready = await engine.configure(front: isFront)
        availability = ready ? .ready : .unavailable
        if ready { engine.start() }
    }

    func stop() {
        ticker?.cancel()
        isRecording = false
        engine.stop()
    }

    func flip() async {
        guard !isRecording else { return }
        isFront.toggle()
        _ = await engine.configure(front: isFront)
    }

    func takePhoto() async -> UIImage? {
        await engine.photo(flash: isFlashOn)
    }

    func startRecording() async {
        guard !isRecording, availability == .ready else { return }
        // Le son des vidéos : demandé une fois ; refusé, la vidéo part muette.
        if AVCaptureDevice.authorizationStatus(for: .audio) == .notDetermined {
            _ = await AVCaptureDevice.requestAccess(for: .audio)
        }
        await engine.enableMicrophone(AVCaptureDevice.authorizationStatus(for: .audio) == .authorized)
        isRecording = true
        recorded = 0
        engine.startRecording(torch: isFlashOn && !isFront)
        let started = Date.now
        ticker = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(100))
                guard let self else { return }
                self.recorded = min(Date.now.timeIntervalSince(started), Self.maxSeconds)
            }
        }
    }

    /// La vidéo filmée ; `nil` si rien n'a été enregistré.
    func stopRecording() async -> URL? {
        guard isRecording else { return nil }
        ticker?.cancel()
        let url = await engine.stopRecording()
        isRecording = false
        return url
    }
}

/// La session de capture, sur sa propre file : AVFoundation ne se touche jamais depuis l'interface.
final class StoryCameraEngine: NSObject, @unchecked Sendable, AVCapturePhotoCaptureDelegate, AVCaptureFileOutputRecordingDelegate {
    let session = AVCaptureSession()
    private let queue = DispatchQueue(label: "diniz.story.camera")
    private let photoOutput = AVCapturePhotoOutput()
    private let movieOutput = AVCaptureMovieFileOutput()
    private var videoInput: AVCaptureDeviceInput?
    private var audioInput: AVCaptureDeviceInput?
    private var photoDone: CheckedContinuation<UIImage?, Never>?
    private var movieDone: CheckedContinuation<URL?, Never>?
    private var recordedURL: URL?
    /// L'enregistrement est demandé mais pas encore commencé ; un arrêt demandé entre-temps attend son début.
    private var isStartingRecording = false
    private var stopWhenStarted = false

    /// Installe (ou change) l'appareil avant ou arrière ; `false` sans appareil photo (le simulateur).
    func configure(front: Bool) async -> Bool {
        await withCheckedContinuation { done in
            queue.async {
                let session = self.session
                session.beginConfiguration()
                session.sessionPreset = .high
                if let old = self.videoInput { session.removeInput(old) }
                guard let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: front ? .front : .back),
                      let input = try? AVCaptureDeviceInput(device: device), session.canAddInput(input) else {
                    session.commitConfiguration()
                    done.resume(returning: false)
                    return
                }
                session.addInput(input)
                self.videoInput = input
                if !session.outputs.contains(self.photoOutput), session.canAddOutput(self.photoOutput) {
                    session.addOutput(self.photoOutput)
                }
                if !session.outputs.contains(self.movieOutput), session.canAddOutput(self.movieOutput) {
                    session.addOutput(self.movieOutput)
                    self.movieOutput.maxRecordedDuration = CMTime(seconds: StoryCamera.maxSeconds, preferredTimescale: 600)
                }
                session.commitConfiguration()
                done.resume(returning: true)
            }
        }
    }

    func enableMicrophone(_ enabled: Bool) async {
        await withCheckedContinuation { (done: CheckedContinuation<Void, Never>) in
            queue.async {
                defer { done.resume() }
                guard enabled, self.audioInput == nil, let mic = AVCaptureDevice.default(for: .audio),
                      let input = try? AVCaptureDeviceInput(device: mic) else { return }
                self.session.beginConfiguration()
                if self.session.canAddInput(input) {
                    self.session.addInput(input)
                    self.audioInput = input
                }
                self.session.commitConfiguration()
            }
        }
    }

    func start() {
        queue.async { if !self.session.isRunning { self.session.startRunning() } }
    }

    func stop() {
        queue.async { if self.session.isRunning { self.session.stopRunning() } }
    }

    func photo(flash: Bool) async -> UIImage? {
        await withCheckedContinuation { done in
            queue.async {
                guard self.session.isRunning, self.photoDone == nil else {
                    done.resume(returning: nil)
                    return
                }
                self.photoDone = done
                let settings = AVCapturePhotoSettings()
                if flash, self.photoOutput.supportedFlashModes.contains(.on) { settings.flashMode = .on }
                self.photoOutput.connection(with: .video).map { self.portrait($0) }
                self.photoOutput.capturePhoto(with: settings, delegate: self)
            }
        }
    }

    func startRecording(torch: Bool) {
        queue.async {
            guard self.session.isRunning, !self.movieOutput.isRecording else { return }
            self.setTorch(torch)
            self.movieOutput.connection(with: .video).map { self.portrait($0) }
            let url = FileManager.default.temporaryDirectory.appendingPathComponent("story-\(UUID().uuidString).mov")
            self.recordedURL = url
            self.isStartingRecording = true
            self.movieOutput.startRecording(to: url, recordingDelegate: self)
        }
    }

    func stopRecording() async -> URL? {
        await withCheckedContinuation { done in
            queue.async {
                guard self.movieOutput.isRecording || self.isStartingRecording else {
                    done.resume(returning: nil)
                    return
                }
                self.movieDone = done
                if self.movieOutput.isRecording {
                    self.movieOutput.stopRecording()
                } else {
                    // Lâché avant que la vidéo ait vraiment commencé : elle s'arrête dès son début.
                    self.stopWhenStarted = true
                }
            }
        }
    }

    private func portrait(_ connection: AVCaptureConnection) {
        if connection.isVideoRotationAngleSupported(90) { connection.videoRotationAngle = 90 }
    }

    private func setTorch(_ on: Bool) {
        guard let device = videoInput?.device, device.hasTorch, (try? device.lockForConfiguration()) != nil else { return }
        device.torchMode = on ? .on : .off
        device.unlockForConfiguration()
    }

    // MARK: - Délégués

    func photoOutput(_ output: AVCapturePhotoOutput, didFinishProcessingPhoto photo: AVCapturePhoto, error: Error?) {
        let image = photo.fileDataRepresentation().flatMap(UIImage.init(data:))
        queue.async {
            self.photoDone?.resume(returning: image)
            self.photoDone = nil
        }
    }

    func fileOutput(_ output: AVCaptureFileOutput, didStartRecordingTo fileURL: URL, from connections: [AVCaptureConnection]) {
        queue.async {
            self.isStartingRecording = false
            if self.stopWhenStarted {
                self.stopWhenStarted = false
                self.movieOutput.stopRecording()
            }
        }
    }

    func fileOutput(
        _ output: AVCaptureFileOutput, didFinishRecordingTo outputFileURL: URL, from connections: [AVCaptureConnection],
        error: Error?
    ) {
        // La minute atteinte s'arrête d'elle-même : la vidéo est bonne quand même.
        let kept = FileManager.default.fileExists(atPath: outputFileURL.path) ? outputFileURL : nil
        queue.async {
            self.setTorch(false)
            self.isStartingRecording = false
            self.stopWhenStarted = false
            if let done = self.movieDone {
                done.resume(returning: kept)
                self.movieDone = nil
            } else {
                self.recordedURL = kept
            }
        }
    }

    /// La vidéo arrêtée d'elle-même au bout d'une minute, si personne ne l'a encore reprise.
    func takeFinishedRecording() async -> URL? {
        await withCheckedContinuation { done in
            queue.async {
                let url = self.movieOutput.isRecording ? nil : self.recordedURL
                self.recordedURL = nil
                done.resume(returning: url)
            }
        }
    }
}

/// Ce que voit l'appareil, en plein écran.
struct StoryCameraPreview: UIViewRepresentable {
    let session: AVCaptureSession

    func makeUIView(context: Context) -> PreviewView {
        let view = PreviewView()
        view.previewLayer.session = session
        view.previewLayer.videoGravity = .resizeAspectFill
        return view
    }

    func updateUIView(_ view: PreviewView, context: Context) {}

    final class PreviewView: UIView {
        override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
        var previewLayer: AVCaptureVideoPreviewLayer { layer as! AVCaptureVideoPreviewLayer }
    }
}
