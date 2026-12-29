import SwiftUI
import DinizDomain

/// Rangée défilante de filtres de salon. `nil` = « Tous ».
public struct DomainChipRow: View {
    private let domains: [ArtDomain]
    private let selection: ArtDomain?
    private let includesAll: Bool
    private let onSelect: (ArtDomain?) -> Void

    public init(domains: [ArtDomain], selection: ArtDomain?, includesAll: Bool, onSelect: @escaping (ArtDomain?) -> Void) {
        self.domains = domains
        self.selection = selection
        self.includesAll = includesAll
        self.onSelect = onSelect
    }

    public var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: DinizSpacing.sm) {
                if includesAll {
                    DinizChip(String(localized: "Tous"), isSelected: selection == nil) { onSelect(nil) }
                }
                ForEach(domains) { domain in
                    DinizChip(domain.label, isSelected: selection == domain) { onSelect(domain) }
                }
            }
            .padding(.horizontal, DinizSpacing.xl)
        }
    }
}
