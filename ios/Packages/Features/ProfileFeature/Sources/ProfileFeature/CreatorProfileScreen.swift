import SwiftUI
import DinizDomain
import DinizUIKit

/// Profil public d'un créateur : nom, aura par domaine, puis sa vitrine (palmarès et œuvres).
public struct CreatorProfileScreen: View {
    @State private var viewModel: CreatorProfileViewModel
    @State private var isShowingAura = false
    private let onBack: (() -> Void)?

    /// - Parameter onBack: page posée sur l'onglet ; une flèche en haut (à gauche, à droite en arabe) la referme.
    public init(viewModel: CreatorProfileViewModel, onBack: (() -> Void)? = nil) {
        _viewModel = State(initialValue: viewModel)
        self.onBack = onBack
    }

    public var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: DinizSpacing.xl) {
                if let profile = viewModel.state.profile {
                    // Sa photo à côté de son nom, sa présentation, ses liens, puis Suivre.
                    VStack(alignment: .leading, spacing: DinizSpacing.md) {
                        HStack(spacing: DinizSpacing.md + 2) {
                            // L'anneau d'aura : douze crans autour de la photo ; sa story en cours l'entoure et s'ouvre
                            // d'un toucher, sinon la photo s'ouvre en grand (le détail de l'aura est sur la ligne d'aura).
                            DinizProfileAvatar(
                                handle: profile.handle, url: profile.avatarURL, name: profile.displayName, size: 72,
                                palier: DinizAuraScale.best(profile.auras)?.palier ?? 0
                            )
                            VStack(alignment: .leading, spacing: DinizSpacing.xs) {
                                Text(profile.displayName)
                                    .font(DinizFont.interface(30, weight: .bold))
                                    .dinizTracking(-0.8)
                                    .lineLimit(2)
                                    .minimumScaleFactor(0.7)
                                    .foregroundStyle(DinizPalette.textPrimary)
                                    .accessibilityAddTraits(.isHeader)
                                Text(profile.pronouns.isEmpty ? "@\(profile.handle)" : "@\(profile.handle) · \(profile.pronouns)")
                                    .font(DinizFont.interface(DinizFontSize.body))
                                    .foregroundStyle(DinizPalette.textSecondary)
                                if !profile.isBlocked {
                                    Button { isShowingAura = true } label: { DinizAuraLine(auras: profile.auras) }
                                        .buttonStyle(.plain)
                                }
                            }
                        }
                        if !profile.bio.isEmpty {
                            Text(profile.bio)
                                .font(DinizFont.interface(DinizFontSize.bodyLarge))
                                .foregroundStyle(DinizPalette.textPrimary)
                                .fixedSize(horizontal: false, vertical: true)
                                // La bio s'aligne du côté où elle commence (à droite si elle est en arabe), sans rien déplacer autour.
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .dinizParagraph(profile.bio)
                        }
                        DinizProfileLinks(links: profile.links)
                        HStack(spacing: DinizSpacing.md) {
                            if !profile.isMe {
                                if profile.isBlocked {
                                    ProfileUnblockButton { viewModel.send(.unblock) }
                                } else {
                                    ProfileFollowButton(isFollowing: profile.isFollowing, isRequested: profile.isRequested) {
                                        viewModel.send(.toggleFollow)
                                    }
                                    ProfileMoreMenu(
                                        name: profile.displayName, handle: viewModel.handle, reporter: viewModel.reporter
                                    ) { viewModel.send(.block) }
                                }
                            }
                        }
                    }
                    .padding(.horizontal, DinizSpacing.xl)
                    // Les mêmes faces que son propre profil : Public (œuvres, aura) et Infinite (ses fils).
                    if !profile.isMe, !profile.isBlocked {
                        DinizTabs(
                            [ProfileFace.publicFace, .echoesFace], selection: $viewModel.face, inset: DinizSpacing.xl
                        ) { face in
                            switch face {
                            case .publicFace: String(localized: "Public")
                            case .echoesFace: String(localized: "Infinite")
                            }
                        }
                        if viewModel.face == .echoesFace {
                            if profile.isLocked {
                                LockedShowcase(isRequested: profile.isRequested).padding(.horizontal, DinizSpacing.xl)
                            } else {
                                EchoProfileSection(handle: viewModel.handle, isMine: false, pinned: viewModel.state.profile?.pinnedThreads ?? [])
                                    .padding(.horizontal, DinizSpacing.xl)
                            }
                        }
                    }
                    if viewModel.face == .publicFace || profile.isMe || profile.isBlocked {
                        if profile.isBlocked {
                            BlockedShowcase().padding(.horizontal, DinizSpacing.xl)
                        } else if profile.isLocked {
                            LockedShowcase(isRequested: profile.isRequested).padding(.horizontal, DinizSpacing.xl)
                        } else {
                            CreatorShowcase(viewModel: viewModel)
                        }
                    }
                } else if viewModel.state.loadState == .failed, viewModel.state.isGone {
                    Text("Ce compte n'est plus disponible")
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(DinizPalette.textSecondary)
                        .multilineTextAlignment(.center)
                        .frame(maxWidth: .infinity, minHeight: 300)
                        .padding(.horizontal, DinizSpacing.xxl)
                } else if viewModel.state.loadState == .failed {
                    DinizLoadFailure(String(localized: "Impossible de charger ce profil")) { viewModel.send(.load) }
                } else {
                    ProgressView().tint(DinizPalette.textSecondary).frame(maxWidth: .infinity, minHeight: 300)
                }
            }
            // Toute la largeur, calée à gauche : sans élément pleine largeur, la colonne se centrerait.
            .frame(maxWidth: .infinity, alignment: .leading)
            // iPad, la page en grand : une colonne de page (en colonne de côté, elle ne change rien).
            .dinizTabletColumn(DinizTablet.pageWidth)
            .padding(.top, onBack == nil ? DinizSpacing.xxl : DinizSpacing.sm)
            .padding(.bottom, DinizSpacing.xxl)
        }
        .safeAreaInset(edge: .top, spacing: 0) {
            if let onBack {
                HStack {
                    Button(action: onBack) {
                        // « Retour » : vers la gauche en français, vers la droite en arabe.
                        Image(systemName: "chevron.backward")
                            .font(.system(size: 20, weight: .semibold))
                            .foregroundStyle(DinizPalette.textPrimary)
                            .frame(width: 44, height: 44)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Retour")
                    Spacer()
                }
                .padding(.horizontal, DinizSpacing.sm)
                .background(DinizPalette.background)
            }
        }
        .background(DinizPalette.background)
        .sheet(isPresented: $isShowingAura) {
            Group {
                if let profile = viewModel.state.profile {
                    DinizAuraSheet(name: profile.displayName, url: profile.avatarURL, auras: profile.auras, isMine: profile.isMe)
                        .dinizFittedSheet()
                }
            }
            .dinizLayer(.transient)
        }
        .onAppear { viewModel.send(.load) }
    }
}

/// L'atelier (grille d'œuvres) d'un créateur, avec l'ouverture en plein écran. Pas de palmarès : il ne compte pas.
struct CreatorShowcase: View {
    let viewModel: CreatorProfileViewModel
    /// Bouton « statistiques » sur mes propres œuvres.
    var onStats: ((Work) -> Void)?
    /// Épingler ou désépingler (appui long), seulement dans mon propre atelier.
    var onPin: ((Work) -> Void)?

    var body: some View {
        let profile = viewModel.state.profile
        VStack(alignment: .leading, spacing: DinizSpacing.xl) {
            VStack(alignment: .leading, spacing: DinizSpacing.sm) {
                label(String(localized: "Atelier")).padding(.horizontal, DinizSpacing.xl)
                if let works = profile?.works, !works.isEmpty {
                    WorkGrid(
                        works: works, onOpen: { viewModel.send(.view(workID: $0.id)) }, onStats: onStats,
                        pinned: profile?.pinned ?? [], onPin: onPin
                    )
                } else {
                    Text("Aucune œuvre publiée pour l'instant.")
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(DinizPalette.textMuted)
                        .padding(.horizontal, DinizSpacing.xl)
                }
            }
        }
        // Sans œuvre, rien ne remplit la largeur : le titre « Atelier » reste calé à gauche, pas au milieu.
        .frame(maxWidth: .infinity, alignment: .leading)
        .onReceive(NotificationCenter.default.publisher(for: .dinizWorkChanged)) { _ in viewModel.send(.load) }
        .fullScreenCover(isPresented: Binding(
            get: { viewModel.state.viewerWorkID != nil },
            set: { if !$0 { viewModel.send(.closeViewer) } }
        )) {
            Group {
                WorkViewer(
                works: viewModel.state.profile?.works ?? [],
                startID: viewModel.state.viewerWorkID,
                session: viewModel.gifts,
                watched: { viewModel.state.watched[$0] ?? 0 },
                why: String(localized: "Atelier du créateur : ses œuvres, de la plus récente à la plus ancienne."),
                // Depuis mon profil seulement : la carte « Continuer » sur mes œuvres qui n'ont pas encore de fil.
                continuesMine: true,
                onProgress: { viewModel.send(.progress(workID: $0, ratio: $1)) },
                onClose: { viewModel.send(.closeViewer) },
                onShow: { viewModel.send(.shown(workID: $0)) }
            )
            }
            .dinizLayer(.reading)
        }
    }

    private func label(_ title: String) -> some View {
        Text(title.uppercased())
            .font(DinizFont.interface(DinizFontSize.label, weight: .medium))
            .dinizTracking(2)
            .foregroundStyle(DinizPalette.textSecondary)
            .accessibilityAddTraits(.isHeader)
    }
}

/// Bouton « Suivre » / « Suivi » du profil (fond clair) : plein pour suivre, contour pour se désabonner.
struct ProfileFollowButton: View {
    let isFollowing: Bool
    let isRequested: Bool
    let action: () -> Void

    private var outlined: Bool { isFollowing || isRequested }

    var body: some View {
        Button(action: action) {
            Text(isFollowing ? String(localized: "Suivi") : (isRequested ? String(localized: "Demandé") : String(localized: "Suivre")))
                .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                .foregroundStyle(outlined ? DinizPalette.textPrimary : DinizPalette.onPrimary)
                .padding(.horizontal, DinizSpacing.lg)
                .frame(height: 32)
                .background {
                    if outlined {
                        Capsule().strokeBorder(DinizPalette.border, lineWidth: 1)
                    } else {
                        Capsule().fill(DinizPalette.textPrimary)
                    }
                }
        }
        .buttonStyle(.plain)
        .accessibilityLabel(isFollowing ? String(localized: "Se désabonner") : (isRequested ? String(localized: "Retirer la demande") : "S'abonner"))
    }
}

/// Vitrine d'un profil privé, vue par quelqu'un qui n'est pas abonné accepté.
private struct LockedShowcase: View {
    let isRequested: Bool

    var body: some View {
        VStack(spacing: DinizSpacing.sm) {
            Image(systemName: "lock")
                .font(.system(size: 26))
                .foregroundStyle(DinizPalette.textPrimary)
                .accessibilityHidden(true)
            Text("Ce profil est privé")
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                .foregroundStyle(DinizPalette.textPrimary)
            Text(isRequested
                 ? "Ta demande est envoyée. Son atelier et son palmarès s'ouvriront quand elle sera acceptée."
                 : "Abonne-toi pour voir ses œuvres, son atelier et son palmarès.")
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.textSecondary)
                .multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, DinizSpacing.xxl)
        .overlay(RoundedRectangle(cornerRadius: DinizRadius.md).strokeBorder(DinizPalette.border, lineWidth: 1))
        .accessibilityElement(children: .combine)
    }
}

/// « … » du profil : bloquer, avec confirmation.
private struct ProfileMoreMenu: View {
    let name: String
    let handle: String
    let reporter: Reporter?
    let onBlock: () -> Void
    @State private var isConfirming = false
    @State private var isReporting = false

    var body: some View {
        Menu {
            if reporter != nil {
                Button("Signaler", systemImage: "flag") { isReporting = true }
            }
            Button("Bloquer", systemImage: "hand.raised", role: .destructive) { isConfirming = true }
        } label: {
            Image(systemName: "ellipsis")
                .font(.system(size: 16, weight: .semibold))
                .foregroundStyle(DinizPalette.textPrimary)
                .frame(width: 44, height: 32)
        }
        .accessibilityLabel("Plus d'options")
        .sheet(isPresented: $isReporting) {
            Group {
                if let reporter {
                    ReportSheet(kind: .account, target: handle, subject: String(localized: "Compte de \(name) (@\(handle))"), reporter: reporter)
                }
            }
            .dinizLayer(.reading)
        }
        .sheet(isPresented: $isConfirming) {
            Group {
                DinizConfirmSheet(
                    title: String(localized: "Bloquer \(name) ?"),
                    lines: [("hand.raised", String(localized: "Vous ne vous verrez plus : ni œuvres, ni aura, ni défis. Vos abonnements sont retirés. Tu pourras débloquer dans Paramètres."))],
                    action: String(localized: "Bloquer"), isDestructive: true, onConfirm: onBlock
                )
            }
            .dinizLayer(.transient)
        }
    }
}

private struct ProfileUnblockButton: View {
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text("Débloquer")
                .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                .foregroundStyle(DinizPalette.textPrimary)
                .padding(.horizontal, DinizSpacing.lg)
                .frame(height: 32)
                .overlay(Capsule().strokeBorder(DinizPalette.border, lineWidth: 1))
        }
        .buttonStyle(.plain)
    }
}

private struct BlockedShowcase: View {
    var body: some View {
        VStack(spacing: DinizSpacing.sm) {
            Image(systemName: "hand.raised").font(.system(size: 26)).foregroundStyle(DinizPalette.textPrimary)
                .accessibilityHidden(true)
            Text("Tu as bloqué ce compte")
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                .foregroundStyle(DinizPalette.textPrimary)
            Text("Ses œuvres n'apparaissent plus dans ton fil, et il ne voit plus les tiennes.")
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.textSecondary)
                .multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, DinizSpacing.xxl)
        .overlay(RoundedRectangle(cornerRadius: DinizRadius.md).strokeBorder(DinizPalette.border, lineWidth: 1))
        .accessibilityElement(children: .combine)
    }
}
