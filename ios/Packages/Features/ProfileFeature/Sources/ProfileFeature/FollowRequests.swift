import SwiftUI
import DinizDomain
import DinizUIKit

/// Petite pastille du Profil : les demandes d'abonnement en attente, sous mon identifiant.
struct FollowRequestsBanner: View {
    let requests: [FollowRequest]
    let onOpen: () -> Void

    var body: some View {
        Button(action: onOpen) {
            HStack(spacing: DinizSpacing.xs) {
                HStack(spacing: -6) {
                    ForEach(requests.prefix(2)) { ringed(DinizAvatar(url: $0.avatarURL, name: $0.displayName, size: 20)) }
                }
                Text(requests.count == 1 ? "1 demande" : "\(requests.count) demandes")
                    .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
                    .foregroundStyle(DinizPalette.textPrimary)
                Image(systemName: "chevron.right")
                    .font(.system(size: 10, weight: .semibold))
                    .foregroundStyle(DinizPalette.textMuted)
            }
            .padding(.leading, 4)
            .padding(.trailing, DinizSpacing.sm)
            .frame(height: 28)
            .overlay(Capsule().strokeBorder(DinizPalette.border, lineWidth: 1))
            .frame(minHeight: 44)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(requests.count == 1 ? "1 demande d'abonnement" : "\(requests.count) demandes d'abonnement")
        .accessibilityHint("Ouvre la liste pour accepter ou refuser")
    }
}

/// Liste des demandes : accepter ou refuser, une par une ; toucher un nom ouvre son profil.
struct FollowRequestsList: View {
    let requests: [FollowRequest]
    let onAnswer: (String, Bool) -> Void
    let onOpen: (String) -> Void

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                Text("Demandes d'abonnement")
                    .font(DinizFont.interface(DinizFontSize.workTitle, weight: .bold))
                    .foregroundStyle(DinizPalette.textPrimary)
                    .padding(.bottom, DinizSpacing.xs)
                    .accessibilityAddTraits(.isHeader)
                Text("Une fois acceptés, ils voient ton atelier et ton palmarès, et comptent parmi tes proches.")
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .padding(.bottom, DinizSpacing.lg)
                ForEach(requests) { request in
                    HStack(spacing: DinizSpacing.md) {
                        Button { onOpen(request.handle) } label: {
                            HStack(spacing: DinizSpacing.md) {
                                DinizAvatar(url: request.avatarURL, name: request.displayName, size: 40)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(request.displayName)
                                        .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                                        .foregroundStyle(DinizPalette.textPrimary)
                                    Text("@\(request.handle)")
                                        .font(DinizFont.interface(DinizFontSize.caption))
                                        .foregroundStyle(DinizPalette.textSecondary)
                                }
                                .multilineTextAlignment(.leading)
                                Spacer(minLength: DinizSpacing.sm)
                            }
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityHint("Ouvre son profil")
                        Button("Refuser") { onAnswer(request.handle, false) }
                            .font(DinizFont.interface(DinizFontSize.body, weight: .medium))
                            .foregroundStyle(DinizPalette.textSecondary)
                            .frame(minHeight: 44)
                        Button { onAnswer(request.handle, true) } label: {
                            Text("Accepter")
                                .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                                .foregroundStyle(DinizPalette.onPrimary)
                                .padding(.horizontal, DinizSpacing.md)
                                .frame(height: 32)
                                .background(Capsule().fill(DinizPalette.textPrimary))
                        }
                        .buttonStyle(.plain)
                    }
                    .padding(.vertical, DinizSpacing.sm)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(DinizSpacing.xl)
        }
        .background(DinizPalette.background.ignoresSafeArea())
        .presentationBackground(DinizPalette.background)
    }
}

/// À côté de mes abonnés : le nombre d'artistes que je suis, écrit de la même façon. Le toucher ouvre la liste.
struct FollowingIndicator: View {
    let following: [FollowedAccount]
    let onOpen: () -> Void

    private var count: Int { following.filter { $0.isFollowing || $0.isRequested }.count }

    var body: some View {
        let label = String(localized: "\(count) abonnements")
        Button(action: onOpen) {
            profileCount(label, number: count)
                .lineLimit(1)
                .frame(minHeight: 32)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
        .accessibilityHint("Ouvre la liste des artistes que tu suis")
    }
}

/// À côté de mon identifiant : le nombre de mes abonnés (visible par moi seul). Le toucher ouvre leur liste.
struct FollowersIndicator: View {
    let count: Int
    let onOpen: () -> Void

    var body: some View {
        let label = String(localized: "\(count) abonnés")
        Button(action: onOpen) {
            profileCount(label, number: count)
                .lineLimit(1)
                .frame(minHeight: 32)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
        .accessibilityHint("Ouvre la liste de tes abonnés")
    }
}

/// « 12 abonnés » : le nombre en gras, le mot en gris. La phrase entière vient du catalogue, avec la forme de pluriel de
/// la langue (« 0 followers », « 3 подписчика ») : jamais un mot choisi par la règle française (0 et 1 au singulier).
func profileCount(_ text: String, number: Int) -> Text {
    var attributed = AttributedString(text)
    attributed.foregroundColor = DinizPalette.textSecondary
    if let range = attributed.range(of: number.formatted()) ?? attributed.range(of: String(number)) {
        attributed[range].foregroundColor = DinizPalette.textPrimary
        attributed[range].inlinePresentationIntent = .stronglyEmphasized
    }
    return Text(attributed)
}

/// Les artistes que je suis : toucher un nom ouvre son profil ; « Suivi » se désabonne (on peut se raviser tant que la
/// liste est ouverte).
struct FollowingList: View {
    let following: [FollowedAccount]
    let onToggle: (String) -> Void
    let onOpen: (String) -> Void

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                Text("Abonnements")
                    .font(DinizFont.interface(DinizFontSize.workTitle, weight: .bold))
                    .foregroundStyle(DinizPalette.textPrimary)
                    .padding(.bottom, DinizSpacing.md)
                    .accessibilityAddTraits(.isHeader)
                if following.isEmpty {
                    Text("Tu ne suis encore personne.")
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(DinizPalette.textSecondary)
                }
                ForEach(following) { person in
                    HStack(spacing: DinizSpacing.md) {
                        Button { onOpen(person.handle) } label: {
                            HStack(spacing: DinizSpacing.md) {
                                DinizAvatar(url: person.avatarURL, name: person.displayName, size: 40)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(person.displayName)
                                        .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                                        .foregroundStyle(DinizPalette.textPrimary)
                                        .lineLimit(1)
                                    Text("@\(person.handle)")
                                        .font(DinizFont.interface(DinizFontSize.caption))
                                        .foregroundStyle(DinizPalette.textSecondary)
                                        .lineLimit(1)
                                }
                                .multilineTextAlignment(.leading)
                                Spacer(minLength: DinizSpacing.sm)
                            }
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityHint("Ouvre son profil")
                        ProfileFollowButton(isFollowing: person.isFollowing, isRequested: person.isRequested) {
                            onToggle(person.handle)
                        }
                    }
                    .padding(.vertical, DinizSpacing.sm)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(DinizSpacing.xl)
        }
        .background(DinizPalette.background.ignoresSafeArea())
        .presentationBackground(DinizPalette.background)
    }
}

/// Mes abonnés : toucher un nom ouvre son profil ; « Retirer » l'enlève tout de suite de mes abonnés (il n'en est pas
/// prévenu).
struct FollowersList: View {
    let followers: [Follower]
    let onRemove: (String) -> Void
    let onOpen: (String) -> Void

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                Text("Abonnés")
                    .font(DinizFont.interface(DinizFontSize.workTitle, weight: .bold))
                    .foregroundStyle(DinizPalette.textPrimary)
                    .padding(.bottom, DinizSpacing.md)
                    .accessibilityAddTraits(.isHeader)
                if followers.isEmpty {
                    Text("Personne ne te suit encore.")
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(DinizPalette.textSecondary)
                }
                ForEach(followers) { person in
                    HStack(spacing: DinizSpacing.md) {
                        Button { onOpen(person.handle) } label: {
                            HStack(spacing: DinizSpacing.md) {
                                DinizAvatar(url: person.avatarURL, name: person.displayName, size: 40)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(person.displayName)
                                        .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                                        .foregroundStyle(DinizPalette.textPrimary)
                                        .lineLimit(1)
                                    Text("@\(person.handle)")
                                        .font(DinizFont.interface(DinizFontSize.caption))
                                        .foregroundStyle(DinizPalette.textSecondary)
                                        .lineLimit(1)
                                }
                                .multilineTextAlignment(.leading)
                                Spacer(minLength: DinizSpacing.sm)
                            }
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityHint("Ouvre son profil")
                        Button { onRemove(person.handle) } label: {
                            Text("Retirer")
                                .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                                .foregroundStyle(DinizPalette.textPrimary)
                                .padding(.horizontal, DinizSpacing.lg)
                                .frame(height: 32)
                                .background(Capsule().strokeBorder(DinizPalette.border, lineWidth: 1))
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(String(localized: "Retirer \(person.displayName) de tes abonnés"))
                    }
                    .padding(.vertical, DinizSpacing.sm)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(DinizSpacing.xl)
        }
        .background(DinizPalette.background.ignoresSafeArea())
        .presentationBackground(DinizPalette.background)
    }
}

/// Photo cerclée du fond, pour les pastilles qui se chevauchent.
private func ringed(_ avatar: DinizAvatar) -> some View {
    avatar.overlay(Circle().strokeBorder(DinizPalette.background, lineWidth: 2))
}
