import SwiftUI
import YoinShared

/// A length as one meta group (Android `durationMetaGroup` / `MetaGroup.Stats`, owner 2026-11-27): hours and
/// minutes a word space apart ("1h 16min"; the minutes left out on the hour, "2h"), or minutes alone under an
/// hour ("44min", "0min" under a minute); seconds are dropped. A unit that is a Latin abbreviation (h, min) sits
/// flush against its number — "1 h 16 min" read as four words; a unit in words keeps its gap: 「1 小时 16 分钟」.
enum LengthMeta {
    struct Part: Hashable, Sendable {
        var value: String
        var unit: String
    }

    static func parts(seconds: Int, hourUnit: String, minuteUnit: String) -> [Part] {
        let totalMinutes = max(seconds, 0) / 60
        let hours = totalMinutes / 60, minutes = totalMinutes % 60
        var out: [Part] = []
        if hours > 0 { out.append(Part(value: "\(hours)", unit: hourUnit)) }
        if minutes > 0 || hours == 0 { out.append(Part(value: "\(minutes)", unit: minuteUnit)) }
        return out
    }

    /// Both units sit against their numbers: abbreviations in Latin letters, not words in another script.
    static func flush(hourUnit: String, minuteUnit: String) -> Bool { setsFlush(hourUnit) && setsFlush(minuteUnit) }

    static func setsFlush(_ unit: String) -> Bool {
        !unit.isEmpty && unit.unicodeScalars.allSatisfy { ("a"..."z").contains($0) || ("A"..."Z").contains($0) }
    }
}

/// [LengthMeta] drawn in a meta line's [role]: each number Medium with tabular figures, its unit Regular at 60 %,
/// all on one baseline (the line's Stat look), the measures `INNER_GAP` apart.
struct LengthMetaGroup: View {
    var seconds: Int
    var role: YoinTokens.TypographyStyle
    var hourUnit = String(localized: "h")
    var minuteUnit = String(localized: "min")

    var body: some View {
        let flush = LengthMeta.flush(hourUnit: hourUnit, minuteUnit: minuteUnit)
        HStack(alignment: .firstTextBaseline, spacing: Tokens.metaLine.INNER_GAP.cg) {
            ForEach(LengthMeta.parts(seconds: seconds, hourUnit: hourUnit, minuteUnit: minuteUnit), id: \.unit) { part in
                HStack(alignment: .firstTextBaseline, spacing: flush ? 0 : Tokens.metaLine.INNER_GAP.cg) {
                    Text(verbatim: part.value).monospacedDigit().yoinRole(role, weight: .medium)
                    Text(verbatim: part.unit).yoinRole(role, weight: .regular).opacity(Tokens.metaLine.MUTED_ALPHA)
                }
            }
        }
    }
}
