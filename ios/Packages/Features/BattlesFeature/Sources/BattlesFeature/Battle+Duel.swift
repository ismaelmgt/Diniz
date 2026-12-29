import Foundation
import DinizDomain
import DinizUIKit

/// Mon résultat dans un duel fini.
enum DuelOutcome {
    case won, lost, draw
}

/// Ce que dit la pastille d'un duel dans « Tes duels ».
struct DuelPill: Equatable {
    enum Tone {
        /// Le duel attend quelque chose de moi.
        case action
        case quiet
        /// Une victoire, une série en cours.
        case aura
    }

    let text: String
    let tone: Tone
}

extension Battle {
    /// Ma participation (je la reconnais, même anonyme).
    var myEntry: BattleEntry? { entries.first(where: \.mine) }

    /// Duel fini avec une seule œuvre : l'autre n'a rien envoyé à temps.
    var isForfeit: Bool { phase == .closed && entries.count == 1 }

    /// Duel fini à égalité : les deux œuvres premières.
    var isDraw: Bool { phase == .closed && entries.count == 2 && entries.allSatisfy { $0.rank == 1 } }

    /// L'œuvre gagnante d'un duel fini (aucune en cas d'égalité).
    var winnerEntry: BattleEntry? {
        guard phase == .closed, !isDraw else { return nil }
        return entries.first { $0.rank == 1 }
    }

    /// L'œuvre qui a perdu, voilée sur l'affiche de la fin.
    var loserEntry: BattleEntry? {
        guard let winner = winnerEntry else { return nil }
        return entries.first { $0.id != winner.id }
    }

    /// Mon résultat, si je joue ce duel et qu'il est fini.
    var outcome: DuelOutcome? {
        guard phase == .closed, myRole == .participant else { return nil }
        if isDraw { return .draw }
        return winnerEntry?.mine == true ? .won : .lost
    }

    /// Le thème à dire dans une phrase : un duel de l'arène n'en a pas, c'est « Arène ».
    var spokenTheme: String { theme.isEmpty ? String(localized: "Arène") : theme }

    /// « Revanche », « La belle », « Finale » ; rien pour un premier duel.
    var roundLabel: String? {
        switch kind {
        case "revenge": String(localized: "Revanche")
        case "belle": String(localized: "La belle")
        case "final": String(localized: "Finale")
        default: nil
        }
    }

    /// Où en est le duel, et s'il attend quelque chose de moi.
    func pill(now: Date = .now) -> DuelPill? {
        switch phase {
        case .waiting:
            return DuelPill(text: String(localized: "Recherche…"), tone: .quiet)
        case .invited:
            return myRole == .invited
                ? DuelPill(text: String(localized: "À accepter"), tone: .action)
                : DuelPill(text: String(localized: "En attente"), tone: .quiet)
        case .creating:
            if myEntrySent { return DuelPill(text: String(localized: "Envoyée"), tone: .quiet) }
            guard let left = DuelClock.left(until: voteStartsAt ?? endsAt, now: now) else {
                return DuelPill(text: String(localized: "À toi"), tone: .action)
            }
            return DuelPill(text: String(localized: "À toi · \(left)"), tone: .action)
        case .announced:
            guard let left = DuelClock.left(until: voteStartsAt ?? endsAt, now: now) else {
                return DuelPill(text: String(localized: "Annoncé"), tone: .action)
            }
            return DuelPill(text: String(localized: "Vote dans \(left)"), tone: .action)
        case .voting:
            guard let left = DuelClock.left(until: endsAt, now: now) else { return DuelPill(text: String(localized: "Vote"), tone: .quiet) }
            return DuelPill(text: String(localized: "Vote · \(left)"), tone: .quiet)
        case .closed:
            if let rematch, score.count == 2 {
                switch rematch {
                case .belle: return DuelPill(text: String(localized: "\(score[0])-\(score[1]) · la belle"), tone: .aura)
                case .revenge: return DuelPill(text: String(localized: "\(score[0])-\(score[1]) · revanche"), tone: .aura)
                }
            }
            switch outcome {
            case .won: return DuelPill(text: String(localized: "Gagné"), tone: .aura)
            case .lost: return DuelPill(text: String(localized: "Perdu"), tone: .quiet)
            case .draw: return DuelPill(text: String(localized: "Égalité"), tone: .quiet)
            case nil: return nil
            }
        case .cancelled:
            return DuelPill(text: String(localized: "Annulé"), tone: .quiet)
        case nil:
            return nil
        }
    }

    /// Battle d'avant les duels : temps restant, attente des réponses ou clôture.
    var statusLine: String {
        switch status {
        case .pending: String(localized: "En attente des réponses")
        case .active: String(localized: "Se termine dans \(BattleBanner.remaining(until: endsAt).lowercased())")
        case .closed: String(localized: "Clôturée")
        case .cancelled: String(localized: "Annulée")
        }
    }
}
