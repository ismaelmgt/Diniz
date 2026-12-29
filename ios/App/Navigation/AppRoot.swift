import SwiftUI
import DinizUIKit
import ProfileFeature

/// Racine : l'écran d'accueil tant qu'aucun compte n'est connecté, puis les onglets.
struct AppRoot: View {
    let container: AppContainer
    @AppStorage(DinizPreferences.themeKey) private var theme = DinizTheme.system
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        Group {
            switch container.session.status {
            case .checking:
                LaunchView(isUnreachable: container.session.isUnreachable)
            case .signedOut:
                OnboardingScreen(session: container.session, serverURL: AppConfiguration.apiBaseURL)
            case .signedIn:
                RootTabView(container: container)
                    .environment(\.workInfo, container.workInfo)
                    .environment(\.dinizSetAside, container.setAsideUndo)
                    .environment(\.dinizPeopleSearch, container.peopleSearch)
                    .environment(\.dinizSaves, container.saveCenter)
                    .environment(\.dinizRelays, container.relayCenter)
                    .environment(\.dinizEcho, container.echoCenter)
                    .environment(\.publicationCenter, container.publicationCenter)
                    .environment(\.dinizResumeClock, container.resumeClock)
                    .task { await container.saveCenter.load() }
                    .task { await container.relayCenter.load() }
                    .task { container.publicationCenter.start() }
                    .task { await container.echoCenter.load() }
                    .task { container.messagesCenter.start() }
                    // Les appels qui arrivent par le temps réel, et les jetons push de ce téléphone pour ce compte.
                    .task {
                        #if DINIZ_CALLS
                        container.voiceCalls?.start()
                        #endif
                        container.pushDevices.signedIn()
                    }
                    // La pastille de l'icône suit ce qui reste à lire : l'activité lue, une conversation lue.
                    .onChange(of: container.messagesCenter.summary.unread) { container.pushDevices.refreshBadge() }
                    .onChange(of: container.profileViewModel.notifications.hasUnread) {
                        container.pushDevices.refreshBadge()
                    }
            }
        }
        .task { await container.session.load() }
        // Déconnecté : la messagerie se tait (plus de temps réel ni de chiffre).
        .onChange(of: container.session.status) { _, status in
            if status == .signedOut {
                container.messagesCenter.stop()
                #if DINIZ_CALLS
                container.voiceCalls?.stop()
                #endif
                container.pushDevices.clearBadge()
            }
        }
        // En arrière-plan, le temps réel de la messagerie se coupe : sans connexion ouverte, le serveur envoie les
        // messages en notification. De retour dans l'app : il reprend et rattrape ce qui est arrivé, la pastille reprend
        // le compte exact (lu ailleurs, sur un autre appareil), le jeton se redemande (notifications rallumées dans les
        // Réglages) et les envois en attente repartent.
        .onChange(of: scenePhase) { _, phase in
            guard case .signedIn = container.session.status else { return }
            switch phase {
            case .background:
                container.messagesCenter.pause()
            case .active:
                container.messagesCenter.start()
                container.pushDevices.refreshBadge()
                // Ce qui est arrivé dans l'activité pendant l'absence : le point de la cloche le montre.
                Task { await container.profileViewModel.notifications.refreshStatus() }
                Task { await DinizPushPermission.refreshRegistration() }
                container.publicationCenter.uploads.resume()
            default:
                break
            }
        }
        .animation(.easeOut(duration: 0.25), value: container.session.status)
        // Filet de sécurité : une page plus étroite que l'écran ne laisse jamais voir le noir de la fenêtre.
        .background(DinizPalette.background.ignoresSafeArea())
        // Taille de texte standard, la même pour tous.
        .dynamicTypeSize(.large)
        // Deux polices dans toute l'app : un texte sans police précisée prend Inter Tight, pas celle du système.
        .font(DinizFont.interface(DinizFontSize.bodyLarge))
        .onChange(of: theme, initial: true) { old, new in new.apply(animated: old != new) }
        // Une fenêtre ouverte plus tard (iPad) prend aussi le thème choisi.
        .dinizTheme(theme)
    }
}
