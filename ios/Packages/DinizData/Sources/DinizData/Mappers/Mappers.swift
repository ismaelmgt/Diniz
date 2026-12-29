import DinizDomain
import DinizNetwork
import OpenAPIRuntime

import Foundation

extension Work {
    init(_ item: Components.Schemas.FeedItem, baseURL: URL) {
        let tag = item.battle.first.map {
            BattleTag(battleID: $0.battleId, theme: $0.theme, entriesCount: $0.entriesCount, endsAt: $0.endsAt)
        }
        self.init(
            item.content, creator: item.creator.displayName, handle: item.creator.handle, aura: item.aura, baseURL: baseURL,
            battle: tag, palier: item.palier, isFollowing: item.isFollowing
        )
        creatorAvatarURL = mediaURL(item.creator.avatarUrl, baseURL: baseURL)
        feedWhy = item.why.flatMap { $0.isEmpty ? nil : $0 }
        genesisFragments = item.genesisFragments ?? 0
        if let by = item.relayedBy {
            sharedBy = WorkSharedBy(kind: .relay, person: Person(by, baseURL: baseURL))
        } else if let by = item.auraBy {
            sharedBy = WorkSharedBy(kind: .aura, person: Person(by, baseURL: baseURL))
        }
    }

    init(
        _ content: Components.Schemas.ContentOut, creator: String, handle: String, aura: Components.Schemas.AuraSummary,
        baseURL: URL, battle: BattleTag? = nil, palier: Int = 0, isFollowing: Bool = false
    ) {
        let gallery = content.gallery.map { WorkMedia($0, baseURL: baseURL) }
        self.init(
            id: content.id,
            domain: ArtDomain(rawValue: content.domain),
            title: content.title,
            creatorHandle: handle,
            creatorName: creator,
            media: WorkMedia(content.media, baseURL: baseURL),
            aura: WorkAura(aura),
            battle: battle,
            creatorPalier: palier,
            isFollowing: isFollowing,
            gallery: gallery.isEmpty ? nil : gallery,
            credits: content.credits.map { WorkCredit(handle: $0.handle, displayName: $0.displayName, role: $0.role) },
            importedFrom: content.importedFrom,
            originalDate: content.originalDate,
            publishedAt: content.createdAt,
            soundURL: content.soundUrl.isEmpty ? nil : URL(string: content.soundUrl, relativeTo: baseURL)?.absoluteURL,
            altText: content.altText,
            habillage: Habillage(rawValue: content.habillage ?? ""),
            page: content.page.map(mapTextPage),
            pages: (content.pages ?? []).map(mapTextPage),
            continued: content.continued ?? false,
            musicCredits: (content.musicCredits ?? []).map(\.credit),
            soundStamp: content.sound.flatMap { mapSoundStamp($0, baseURL: baseURL) },
            soundStamps: (content.sounds ?? []).compactMap { mapSoundStamp($0, baseURL: baseURL) }
        )
        warning = content.warning.flatMap { $0.isEmpty ? nil : $0 }
        remixOpen = content.remixOpen ?? false
        remixOf = content.remixOf.map(RemixOrigin.init)
    }

    /// Une œuvre de la page d'un son : son créateur, sans son aura (la page ne la montre pas).
    init(sounding content: Components.Schemas.ContentOut, creator: String, handle: String, baseURL: URL) {
        self.init(
            content, creator: creator, handle: handle,
            aura: .init(contentId: content.id, contested: false, hasToday: false, minus: 0, plus: 0, todayPercent: 0), baseURL: baseURL
        )
    }

}

extension WorkAura {
    init(_ summary: Components.Schemas.AuraSummary) {
        self.init(
            plus: summary.plus,
            minus: summary.minus,
            contested: summary.contested,
            todayPercent: summary.hasToday ? summary.todayPercent : nil
        )
    }
}

extension MyWorkAura {
    init(_ mine: Components.Schemas.MyGiftOut) {
        self.init(points: mine.points, cap: mine.cap, isOwn: mine.own ?? false)
    }
}

extension Account {
    init(_ account: Components.Schemas.AccountOut, baseURL: URL) {
        self.init(
            id: account.id, handle: account.handle, displayName: account.displayName, verified: account.verified,
            avatarURL: mediaURL(account.avatarUrl ?? "", baseURL: baseURL), bio: account.bio ?? "",
            pronouns: account.pronouns ?? "", links: account.links ?? [], pinned: account.pinned ?? []
        )
        pinnedThreads = account.pinnedThreads ?? []
    }

    init(_ me: Components.Schemas.MeOut, baseURL: URL) {
        self.init(
            id: me.id, handle: me.handle, displayName: me.displayName, verified: me.verified, hasPassword: me.hasPassword,
            isPrivate: me.isPrivate, challengePolicy: ChallengePolicy(rawValue: me.challengePolicy.rawValue) ?? .everyone,
            avatarURL: mediaURL(me.avatarUrl ?? "", baseURL: baseURL), bio: me.bio ?? "", pronouns: me.pronouns ?? "",
            links: me.links ?? [], pinned: me.pinned ?? [], recoveryCodesLeft: me.recoveryCodesLeft ?? 0
        )
        pinnedThreads = me.pinnedThreads ?? []
        email = me.email ?? ""
    }
}

/// Un cachet de son ; `nil` : aucun (id vide : pas de son, ou coupé le temps d'un examen).
func mapSoundStamp(_ stamp: Components.Schemas.SoundStampOut, baseURL: URL) -> SoundStamp? {
    guard let id = stamp.id, !id.isEmpty else { return nil }
    return SoundStamp(
        id: id, name: stamp.name ?? "", authorHandle: stamp.authorHandle ?? "", isOriginal: stamp.isOriginal ?? false,
        coverURL: mediaURL(stamp.coverUrl ?? "", baseURL: baseURL)
    )
}

/// Adresse complète d'un fichier servi par le serveur (photo de profil…) ; `nil` si vide.
func mediaURL(_ path: String?, baseURL: URL) -> URL? {
    guard let path, !path.isEmpty else { return nil }
    return URL(string: path, relativeTo: baseURL)?.absoluteURL
}

/// Toute erreur technique devient « indisponible » ; les refus métier gardent leur message.
func mapUnavailable<T>(_ work: () async throws -> T) async throws -> T {
    do {
        return try await work()
    } catch let failure as DinizFailure {
        throw failure
    } catch {
        throw DinizFailure.unavailable
    }
}

extension DomainAura {
    init(_ card: Components.Schemas.DomainAuraOut) {
        self.init(
            domain: ArtDomain(rawValue: card.domain.rawValue) ?? .cinema,
            score: card.score,
            palier: card.palier,
            peers: card.peers,
            publicLevel: card._public,
            trendPercent: card.hasTrend ? card.trendPercent : nil
        )
    }
}

extension WorkMedia {
    init(_ media: Components.Schemas.MediaOut, baseURL: URL) {
        self.init(
            kind: media.kind == .video ? .video : .image,
            url: URL(string: media.url, relativeTo: baseURL)?.absoluteURL ?? baseURL,
            dominantColorHex: media.dominantColor,
            width: media.width,
            height: media.height,
            posterURL: (media.posterUrl ?? "").isEmpty ? nil : URL(string: media.posterUrl ?? "", relativeTo: baseURL)?.absoluteURL,
            texts: (media.texts ?? []).map(TextLayer.init),
            ecoURL: mediaURL(media.ecoUrl, baseURL: baseURL),
            standardURL: mediaURL(media.standardUrl, baseURL: baseURL),
            streamURL: mediaURL(media.streamUrl, baseURL: baseURL)
        )
    }
}

extension TextLayer {
    init(_ out: Components.Schemas.TextLayer) {
        self.init(
            text: out.text, style: Style(rawValue: out.style?.rawValue ?? "titre") ?? .titre, color: out.color ?? "#FFFFFF",
            x: out.x ?? 0.5, y: out.y ?? 0.5, size: out.size ?? 0.08, rotation: out.rotation ?? 0,
            start: out.start ?? 0, end: out.end ?? 0, font: Font(rawValue: out.font?.rawValue ?? "") ?? .auto,
            align: Align(rawValue: out.align?.rawValue ?? "center") ?? .center
        )
    }

    var payload: Components.Schemas.TextLayer {
        .init(
            align: .init(rawValue: align.rawValue), color: color, end: end, font: .init(rawValue: font.rawValue),
            rotation: rotation, size: size, start: start, style: .init(rawValue: style.rawValue), text: text, x: x, y: y
        )
    }
}

/// Une page de texte telle que le serveur la décrit.
func mapTextPage(_ page: Components.Schemas.PageIn) -> TextPage {
    TextPage(
        layout: page.layout.flatMap { TextPage.Layout(rawValue: $0.rawValue) } ?? .page,
        paper: TextPage.paper(hex: page.paper ?? ""), heading: page.heading ?? "", body: page.body ?? ""
    )
}

extension RemixOrigin {
    init(_ out: Components.Schemas.RemixOfOut) {
        self.init(contentID: out.contentId, handle: out.handle, name: out.displayName, title: out.title)
    }
}

extension Person {
    init(_ out: Components.Schemas.CreatorOut, baseURL: URL) {
        self.init(handle: out.handle, displayName: out.displayName, avatarURL: mediaURL(out.avatarUrl, baseURL: baseURL))
    }
}
