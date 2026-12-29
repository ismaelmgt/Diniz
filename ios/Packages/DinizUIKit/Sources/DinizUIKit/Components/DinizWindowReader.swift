import SwiftUI
import UIKit

/// La fenêtre où la vue est affichée, relue chaque fois que cette fenêtre change de taille. Sur iPad, DINIZ peut
/// s'ouvrir dans plusieurs fenêtres côte à côte, redimensionnables : chaque vue lit la sienne, jamais « la première
/// fenêtre de l'app ». À poser en arrière-plan d'une vue.
struct DinizWindowReader: UIViewRepresentable {
    let onChange: @MainActor (UIWindow) -> Void

    func makeUIView(context: Context) -> Probe {
        let probe = Probe()
        probe.isUserInteractionEnabled = false
        probe.onChange = onChange
        return probe
    }

    func updateUIView(_ probe: Probe, context: Context) {
        probe.onChange = onChange
    }

    final class Probe: UIView {
        var onChange: (@MainActor (UIWindow) -> Void)?
        private var observation: NSKeyValueObservation?

        override func didMoveToWindow() {
            super.didMoveToWindow()
            observation = nil
            guard let scene = window?.windowScene else { return }
            report()
            // La fenêtre redimensionnée (Split View, Stage Manager, iPhone Duo plié ou ouvert).
            observation = scene.observe(\.effectiveGeometry) { [weak self] _, _ in
                MainActor.assumeIsolated { self?.report() }
            }
        }

        /// Hors de la mise à jour en cours de SwiftUI : la vue peut changer son état sans avertissement.
        private func report() {
            DispatchQueue.main.async { [weak self] in
                guard let self, let window = self.window else { return }
                self.onChange?(window)
            }
        }
    }
}
