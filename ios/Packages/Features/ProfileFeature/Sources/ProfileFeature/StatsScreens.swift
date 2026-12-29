import SwiftUI
import DinizDomain
import DinizUIKit

/// Vue d'ensemble de mes statistiques (Paramètres → Statistiques).
struct StatsScreen: View {
    @Bindable var stats: StatsViewModel

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                periodPicker.padding(.top, DinizSpacing.md)
                if let s = stats.stats {
                    StatsHeader(title: String(localized: "MON AURA"))
                    tiles([
                        StatTile(value: signed(s.auraReceived), label: String(localized: "Aura reçue"), trend: s.trendPercent),
                        StatTile(value: "\(s.donorsCount)", label: String(localized: "Ont donné")),
                        StatTile(value: number(s.auraNegative), label: String(localized: "Aura négative")),
                        StatTile(value: "\(s.followersCount)", label: String(localized: "Abonnés")),
                    ])
                    StatsHeader(title: String(localized: "MES ŒUVRES"))
                    tiles([
                        StatTile(value: s.views.formatted(), label: String(localized: "Vues")),
                        StatTile(value: percent(s.completionRate), label: String(localized: "Vues jusqu'au bout")),
                    ])
                    StatsHeader(title: String(localized: "MA GÉNÉROSITÉ"))
                    StatsLine(label: String(localized: "Aura donnée"), value: number(s.auraGiven))
                    StatsLine(label: String(localized: "Créateurs soutenus"), value: "\(s.creatorsSupported)")
                    StatsHeader(title: String(localized: "DÉTAIL"))
                    NavigationLink { DonorsPage(stats: stats) } label: { StatsLink(icon: "sparkles", title: String(localized: "Qui m'a donné de l'aura")) }
                    NavigationLink { WorksStatsPage(stats: stats) } label: { StatsLink(icon: "photo", title: String(localized: "Par œuvre")) }
                    exportButton.padding(.top, DinizSpacing.xl)
                    Text("Le nombre d'abonnés est visible par toi seul.")
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(DinizPalette.textMuted)
                        .padding(.top, DinizSpacing.lg)
                } else if stats.loadState == .failed {
                    DinizLoadFailure(String(localized: "Impossible de charger tes statistiques")) { Task { await stats.load() } }
                        .padding(.top, DinizSpacing.xl)
                } else {
                    ProgressView().tint(DinizPalette.textSecondary).frame(maxWidth: .infinity, minHeight: 240)
                }
            }
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.bottom, DinizSpacing.xxl)
        }
        .background(DinizPalette.background)
        .navigationTitle("Statistiques")
        .navigationBarTitleDisplayMode(.inline)
        .task { await stats.load() }
    }

    private var periodPicker: some View {
        Picker("Période", selection: Binding(get: { stats.period }, set: { p in Task { await stats.select(p) } })) {
            ForEach(StatsPeriod.allCases, id: \.self) { Text($0.label).tag($0) }
        }
        .pickerStyle(.segmented)
    }

    @ViewBuilder
    private var exportButton: some View {
        VStack(spacing: DinizSpacing.xs) {
            if let url = stats.exportURL {
                ShareLink(item: url) { exportLabel(String(localized: "Partager le fichier CSV"), icon: "square.and.arrow.up") }
            } else {
                Button { Task { await stats.export() } } label: {
                    exportLabel(stats.isExporting ? String(localized: "Préparation…") : String(localized: "Exporter en CSV"), icon: "arrow.down.to.line")
                }
                .disabled(stats.isExporting)
            }
            Text(stats.message ?? String(localized: "Aura, vues et œuvres · s'ouvre dans Excel, Numbers ou Sheets"))
                .font(DinizFont.interface(DinizFontSize.caption))
                .foregroundStyle(stats.message == nil ? DinizPalette.textSecondary : DinizPalette.auraText)
                .multilineTextAlignment(.center)
        }
        .buttonStyle(.plain)
    }

    private func exportLabel(_ title: String, icon: String) -> some View {
        Label(title, systemImage: icon)
            .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
            .foregroundStyle(DinizPalette.textPrimary)
            .frame(maxWidth: .infinity, minHeight: 48)
            .overlay(Capsule().strokeBorder(DinizPalette.border, lineWidth: 1))
    }

    private func tiles(_ items: [StatTile]) -> some View {
        LazyVGrid(columns: [GridItem(.flexible(), spacing: DinizSpacing.sm), GridItem(.flexible())], spacing: DinizSpacing.sm) {
            ForEach(items.indices, id: \.self) { items[$0] }
        }
    }
}

/// Qui m'a donné de l'aura, et combien.
private struct DonorsPage: View {
    @Bindable var stats: StatsViewModel

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                Picker("Ordre", selection: $stats.donorOrder) {
                    Text("Par personne").tag(StatsViewModel.DonorOrder.byAura)
                    Text("Récents").tag(StatsViewModel.DonorOrder.recent)
                }
                .pickerStyle(.segmented)
                .padding(.top, DinizSpacing.md)
                StatsHeader(title: String(localized: "\(stats.period.label.uppercased()) · \(stats.donors.count) DONATEURS"))
                if stats.donors.isEmpty {
                    Text("Personne ne t'a encore donné d'aura sur cette période.")
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(DinizPalette.textSecondary)
                }
                ForEach(stats.sortedDonors) { donor in
                    HStack(spacing: DinizSpacing.md) {
                        DinizAvatar(url: donor.avatarURL, name: donor.displayName, size: 36)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(donor.displayName)
                                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                                .foregroundStyle(DinizPalette.textPrimary)
                            Text((donor.giftsCount == 1 ? String(localized: "1 fois") : String(localized: "\(donor.giftsCount) fois")) + (donor.isClose ? String(localized: " · proche") : ""))
                                .font(DinizFont.interface(DinizFontSize.caption))
                                .foregroundStyle(DinizPalette.textSecondary)
                        }
                        Spacer()
                        Text(signed(donor.aura))
                            .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                            .foregroundStyle(donor.aura >= 0 ? DinizPalette.auraText : DinizPalette.textSecondary)
                    }
                    .padding(.vertical, DinizSpacing.sm)
                    .overlay(alignment: .bottom) { Rectangle().fill(DinizPalette.border).frame(height: 0.5) }
                    .accessibilityElement(children: .combine)
                }
                Text("L'aura donnée est publique : chacun voit aussi ce qu'il a donné.")
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(DinizPalette.textMuted)
                    .padding(.top, DinizSpacing.lg)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.bottom, DinizSpacing.xxl)
        }
        .background(DinizPalette.background)
        .navigationTitle("Aura reçue")
        .navigationBarTitleDisplayMode(.inline)
        .task { await stats.loadDonors() }
    }
}

/// Liste de mes œuvres avec leurs chiffres principaux.
private struct WorksStatsPage: View {
    @Bindable var stats: StatsViewModel

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                StatsHeader(title: String(localized: "DEPUIS LA PUBLICATION"))
                if stats.works.isEmpty {
                    Text("Aucune œuvre publiée pour l'instant.")
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(DinizPalette.textSecondary)
                }
                ForEach(stats.works) { work in
                    NavigationLink { WorkStatsPage(stats: stats, workID: work.id) } label: {
                        HStack(spacing: DinizSpacing.md) {
                            WorkThumb(media: work.media).frame(width: 44, height: 58)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(work.title)
                                    .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                                    .foregroundStyle(DinizPalette.textPrimary)
                                    .lineLimit(1)
                                Text(work.donorsCount > 1 ? String(localized: "\(work.views.formatted()) vues · \(work.donorsCount) personnes ont donné") : String(localized: "\(work.views.formatted()) vues · \(work.donorsCount) personne a donné"))
                                    .font(DinizFont.interface(DinizFontSize.caption))
                                    .foregroundStyle(DinizPalette.textSecondary)
                            }
                            .multilineTextAlignment(.leading)
                            Spacer()
                            Text(signed(work.auraPositive))
                                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                                .foregroundStyle(DinizPalette.auraText)
                            Image(systemName: "chevron.right")
                                .font(.system(size: 13, weight: .semibold))
                                .foregroundStyle(DinizPalette.textMuted)
                        }
                        .padding(.vertical, DinizSpacing.sm)
                        .overlay(alignment: .bottom) { Rectangle().fill(DinizPalette.border).frame(height: 0.5) }
                    }
                    .buttonStyle(.plain)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.bottom, DinizSpacing.xxl)
        }
        .background(DinizPalette.background)
        .navigationTitle("Par œuvre")
        .navigationBarTitleDisplayMode(.inline)
        .task { await stats.loadWorks() }
    }
}

/// Métriques d'une œuvre : depuis « Par œuvre » ou le bouton de l'atelier.
struct WorkStatsPage: View {
    @Bindable var stats: StatsViewModel
    let workID: String

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                if let w = stats.work, w.id == workID {
                    WorkThumb(media: w.media)
                        .frame(maxWidth: .infinity)
                        .frame(height: 180)
                        .clipShape(RoundedRectangle(cornerRadius: DinizRadius.md))
                        .padding(.top, DinizSpacing.md)
                    Text("\(w.domain.salonLabel) · publiée le \(w.publishedAt.formatted(.dateTime.day().month(.wide)))")
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(DinizPalette.textSecondary)
                        .padding(.top, DinizSpacing.xs)
                    StatsHeader(title: String(localized: "RÉSUMÉ"))
                    LazyVGrid(columns: [GridItem(.flexible(), spacing: DinizSpacing.sm), GridItem(.flexible())], spacing: DinizSpacing.sm) {
                        StatTile(value: signed(w.auraPositive + w.auraNegative), label: String(localized: "Aura"), trend: w.trendTodayPercent, trendSuffix: " aujourd'hui")
                        StatTile(value: "\(w.donorsCount)", label: String(localized: "Ont donné"))
                        StatTile(value: w.views.formatted(), label: String(localized: "Vues"))
                        StatTile(value: percent(w.completionRate), label: String(localized: "Jusqu'au bout"))
                    }
                    StatsHeader(title: String(localized: "D'OÙ VIENNENT LES VUES"))
                    SourceBar(label: String(localized: "Fil"), share: w.fromFeed)
                    // Les vues venues d'un salon, du temps où il existait : montrées seulement s'il y en a.
                    if w.fromSalon > 0 { SourceBar(label: String(localized: "Salon"), share: w.fromSalon) }
                    SourceBar(label: String(localized: "Profil"), share: w.fromProfile)
                    StatsHeader(title: String(localized: "DONS SUR CETTE ŒUVRE"))
                    StatsLine(label: String(localized: "Positifs"), value: signed(w.auraPositive))
                    StatsLine(label: String(localized: "Négatifs"), value: number(w.auraNegative))
                    Text("Visible par toi seul.")
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(DinizPalette.textMuted)
                        .padding(.top, DinizSpacing.lg)
                } else {
                    ProgressView().tint(DinizPalette.textSecondary).frame(maxWidth: .infinity, minHeight: 240)
                }
            }
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.bottom, DinizSpacing.xxl)
        }
        .background(DinizPalette.background)
        .navigationTitle(stats.work?.id == workID ? stats.work?.title ?? String(localized: "Œuvre") : String(localized: "Œuvre"))
        .navigationBarTitleDisplayMode(.inline)
        .task { await stats.open(workID: workID) }
    }
}

// MARK: - Éléments

private struct StatsHeader: View {
    let title: String

    var body: some View {
        Text(title)
            .font(DinizFont.interface(DinizFontSize.label, weight: .medium))
            .dinizTracking(2)
            .foregroundStyle(DinizPalette.textMuted)
            .padding(.top, DinizSpacing.xl)
            .padding(.bottom, DinizSpacing.sm)
            .accessibilityAddTraits(.isHeader)
    }
}

/// Tuile chiffrée ; la tendance s'affiche en « ▲ 12 % », jamais en courbe.
private struct StatTile: View {
    let value: String
    let label: String
    var trend: Double?
    var trendSuffix = ""

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(value)
                .font(DinizFont.interface(DinizFontSize.title, weight: .bold))
                .dinizTracking(-0.8)
                .foregroundStyle(DinizPalette.textPrimary)
                .lineLimit(1)
                .minimumScaleFactor(0.6)
            HStack(spacing: DinizSpacing.xs) {
                Text(label)
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(DinizPalette.textSecondary)
                if let trend {
                    Text("\(trend >= 0 ? "▲" : "▼") \(Int(abs(trend).rounded())) %\(trendSuffix)")
                        .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
                        .foregroundStyle(DinizPalette.textPrimary)
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(DinizSpacing.md)
        .background(RoundedRectangle(cornerRadius: DinizRadius.md).fill(DinizPalette.surface))
        .accessibilityElement(children: .combine)
    }
}

private struct StatsLine: View {
    let label: String
    let value: String

    var body: some View {
        HStack {
            Text(label).foregroundStyle(DinizPalette.textPrimary)
            Spacer()
            Text(value).foregroundStyle(DinizPalette.textSecondary)
        }
        .font(DinizFont.interface(DinizFontSize.bodyLarge))
        .padding(.vertical, DinizSpacing.md)
        .overlay(alignment: .bottom) { Rectangle().fill(DinizPalette.border).frame(height: 0.5) }
        .accessibilityElement(children: .combine)
    }
}

private struct StatsLink: View {
    let icon: String
    let title: String

    var body: some View {
        HStack(spacing: DinizSpacing.md) {
            Image(systemName: icon).font(.system(size: 17)).frame(width: 24)
            Text(title).font(DinizFont.interface(DinizFontSize.bodyLarge))
            Spacer()
            Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(DinizPalette.textMuted)
        }
        .foregroundStyle(DinizPalette.textPrimary)
        .padding(.vertical, DinizSpacing.md)
        .contentShape(Rectangle())
        .overlay(alignment: .bottom) { Rectangle().fill(DinizPalette.border).frame(height: 0.5) }
    }
}

private struct SourceBar: View {
    let label: String
    let share: Double

    var body: some View {
        HStack(spacing: DinizSpacing.md) {
            Text(label)
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.textPrimary)
                .lineLimit(1)
                .minimumScaleFactor(0.6)
                .frame(width: 56, alignment: .leading)
            GeometryReader { proxy in
                Capsule().fill(DinizPalette.border)
                    .overlay(alignment: .leading) {
                        Capsule().fill(DinizPalette.textPrimary).frame(width: proxy.size.width * min(max(share, 0), 1))
                    }
            }
            .frame(height: 6)
            Text(percent(share))
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.textSecondary)
                .frame(width: 44, alignment: .trailing)
        }
        .padding(.vertical, DinizSpacing.xs)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(label) : \(percent(share)) des vues")
    }
}

private struct WorkThumb: View {
    let media: WorkMedia

    var body: some View {
        (Color(dinizHexString: media.dominantColorHex) ?? DinizPalette.surfaceRaised)
            .overlay {
                if media.kind == .image {
                    AsyncImage(url: media.url) { phase in
                        if let image = phase.image { image.resizable().scaledToFill() } else { Color.clear }
                    }
                } else {
                    VideoThumbnail(url: media.url)
                }
            }
            .clipped()
            .clipShape(RoundedRectangle(cornerRadius: DinizRadius.sm))
            .accessibilityHidden(true)
    }
}

private func number(_ value: Double) -> String {
    value.formatted(.number.precision(.fractionLength(0...1)))
}

private func signed(_ value: Double) -> String {
    (value > 0 ? "+" : "") + number(value)
}

private func percent(_ share: Double) -> String {
    String(localized: "\(Int((share * 100).rounded())) %")
}
