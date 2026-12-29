import SwiftUI
import UIKit
import UniformTypeIdentifiers

/// L'appareil du téléphone : un média pris sur le moment rejoint la publication. Il ne prend que ce que la forme
/// attend : des photos pour une image, des vidéos pour un film ; les deux seulement là où la forme le permet.
struct CameraCapture: UIViewControllerRepresentable {
    enum Kind { case photo, video, both }

    enum Result {
        case photo(UIImage)
        /// Vidéo déplacée dans le dossier temporaire de l'app, à l'abri du ménage de l'appareil.
        case video(URL)
    }

    var kind: Kind = .both
    let onCapture: (Result) -> Void
    @Environment(\.dismiss) private var dismiss

    /// Faux sur le simulateur ou sans appareil photo : le bouton n'apparaît pas.
    static var isAvailable: Bool { UIImagePickerController.isSourceTypeAvailable(.camera) }

    func makeUIViewController(context: Context) -> UIImagePickerController {
        let picker = UIImagePickerController()
        picker.sourceType = .camera
        switch kind {
        case .photo:
            picker.mediaTypes = [UTType.image.identifier]
            picker.cameraCaptureMode = .photo
        case .video:
            picker.mediaTypes = [UTType.movie.identifier]
            picker.cameraCaptureMode = .video
        case .both:
            picker.mediaTypes = [UTType.image.identifier, UTType.movie.identifier]
        }
        // La meilleure qualité que propose l'appareil, et le flash au choix de l'appareil.
        picker.videoQuality = .typeHigh
        picker.videoMaximumDuration = 600
        if UIImagePickerController.isFlashAvailable(for: .rear) { picker.cameraFlashMode = .auto }
        picker.delegate = context.coordinator
        return picker
    }

    func updateUIViewController(_ picker: UIImagePickerController, context: Context) {}

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    @MainActor
    final class Coordinator: NSObject, UIImagePickerControllerDelegate, UINavigationControllerDelegate {
        private let parent: CameraCapture

        init(_ parent: CameraCapture) {
            self.parent = parent
        }

        func imagePickerController(
            _ picker: UIImagePickerController, didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey: Any]
        ) {
            if let movie = info[.mediaURL] as? URL {
                let kept = FileManager.default.temporaryDirectory
                    .appendingPathComponent("appareil-\(UUID().uuidString).\(movie.pathExtension)")
                if (try? FileManager.default.moveItem(at: movie, to: kept)) != nil {
                    parent.onCapture(.video(kept))
                }
            } else if let image = info[.originalImage] as? UIImage {
                parent.onCapture(.photo(image))
            }
            parent.dismiss()
        }

        func imagePickerControllerDidCancel(_ picker: UIImagePickerController) {
            parent.dismiss()
        }
    }
}
