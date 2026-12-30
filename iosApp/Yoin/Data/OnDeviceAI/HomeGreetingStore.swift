import Foundation
import Observation
import YoinShared

/// One account's greetings for one day and language (Android DailyHomeGreetings), as stored.
struct StoredHomeGreetings: Codable, Equatable, Sendable {
    var day: Int64
    var localeTag: String
    var profileId: String
    var morning: String?
    var afternoon: String?
    var evening: String?
    var cuesFingerprint: String
    var refreshCount: Int

    init(day: Int64, localeTag: String, profileId: String, morning: String?, afternoon: String?, evening: String?,
         cuesFingerprint: String = "", refreshCount: Int = 0) {
        self.day = day
        self.localeTag = localeTag
        self.profileId = profileId
        self.morning = morning
        self.afternoon = afternoon
        self.evening = evening
        self.cuesFingerprint = cuesFingerprint
        self.refreshCount = refreshCount
    }

    init(_ k: DailyHomeGreetings) {
        self.init(day: k.day, localeTag: k.localeTag, profileId: k.profileId, morning: k.morning,
                  afternoon: k.afternoon, evening: k.evening, cuesFingerprint: k.cuesFingerprint,
                  refreshCount: Int(k.refreshCount))
    }

    var kotlin: DailyHomeGreetings {
        YoinOnDeviceAi.shared.greetings(day: day, localeTag: localeTag, profileId: profileId, morning: morning,
                                        afternoon: afternoon, evening: evening, cuesFingerprint: cuesFingerprint,
                                        refreshCount: Int32(refreshCount))
    }

    var hasAny: Bool { morning != nil || afternoon != nil || evening != nil }
}

/// Today's three on-device greetings for Home's header, per account (Android HomeGreetingStore): generated
/// once a day in one call while Yoin is open, so the header shows its line at once on the next launch with no
/// model wait. An evening visit also writes the next day's (YOI-156), kept beside today's and used once that day
/// is today, so its first opening already has a line. The rules (slots, when to generate, the upcoming-slot merge,
/// the 7-day phrase history, the prompt and the validator) are `:shared`'s `YoinOnDeviceAi`, the same as Android's;
/// this keeps them in UserDefaults. Anything missing, stale or in another language leaves Home on its static greeting.
@MainActor
@Observable
final class HomeGreetingStore {
    static let shared = HomeGreetingStore()

    /// Android GenerationOutcome (no AICore quota or foreground refusals on iOS).
    enum Outcome: Equatable { case generated, alreadyReady, unusable, busy, failed }

    /// Every account's cached day, by profile id.
    private(set) var greetings: [String: StoredHomeGreetings]
    /// The sets written the evening before, by profile id; each counts only on its own day (shared setFor).
    private(set) var ahead: [String: StoredHomeGreetings]
    @ObservationIgnored private let defaults: UserDefaults
    @ObservationIgnored private let now: () -> Date
    @ObservationIgnored private let timeZone: () -> TimeZone
    @ObservationIgnored private let language: () -> String

    private static let greetingsKey = "onDeviceHomeGreetings"
    private static let aheadKey = "onDeviceHomeGreetingsNextDay"
    private static let nextTriesKey = "onDeviceHomeGreetingsNextDayMisses"
    private static let attemptsKey = "onDeviceHomeGreetingsAttempted"
    private static let missesKey = "onDeviceHomeGreetingsMisses"
    private static func historyKey(_ lang: String) -> String { "onDeviceHomeGreetingsHistory_\(lang)" }

    private var ai: YoinOnDeviceAi { .shared }

    init(defaults: UserDefaults = .standard, now: @escaping () -> Date = Date.init,
         timeZone: @escaping () -> TimeZone = { .current }, language: @escaping () -> String = { OnDeviceLanguage.app }) {
        self.defaults = defaults
        self.now = now
        self.timeZone = timeZone
        self.language = language
        func stored(_ key: String) -> [String: StoredHomeGreetings] {
            defaults.data(forKey: key)
                .flatMap { try? JSONDecoder().decode([String: StoredHomeGreetings].self, from: $0) } ?? [:]
        }
        greetings = stored(Self.greetingsKey)
        ahead = stored(Self.aheadKey)
    }

    /// What [profileId] holds for [day]: written that day, or the evening before.
    private func setFor(_ profileId: String, day: Int64, lang: String) -> DailyHomeGreetings? {
        ai.setFor(cached: greetings[profileId]?.kotlin, ahead: ahead[profileId]?.kotlin, day: day, lang: lang)
    }

    /// The prompt language now ("zh" / "en").
    var lang: String { ai.normalizeLocale(languageTag: language()) }

    /// The local day number at [date].
    func today(_ date: Date? = nil) -> Int64 {
        let d = date ?? now()
        let ms = Int64(d.timeIntervalSince1970 * 1000)
        return ai.dayOf(epochMs: ms, utcOffsetMs: Int64(timeZone().secondsFromGMT(for: d)) * 1000)
    }

    func hour(_ date: Date? = nil) -> Int {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = timeZone()
        return cal.component(.hour, from: date ?? now())
    }

    /// Home's line at [date] for [profileId], or nil for the static greeting. At noon (11–13) an afternoon line
    /// that says "afternoon" / 下午 waits (Android cachedFor's isNoon); after midnight the evening's line is the new
    /// day's, so one about that evening waits too (shared HomeGreetingSchedule.textAt).
    func text(at date: Date, profileId: String?) -> String? {
        let h = hour(date), today = today(date), lang = lang
        return ai.greetingText(cached: setFor(profileId ?? "", day: today, lang: lang), today: today, lang: lang,
                               hour: Int32(h))
    }

    /// Whether a visit should look at [profileId]'s greetings (a line is missing and may be asked for, or an
    /// upcoming slot may refresh).
    func needsGeneration(profileId: String) -> Bool {
        ai.needsAsk(cached: setFor(profileId, day: today(), lang: lang), today: today(), lang: lang,
                    currentSlot: ai.slotAtHour(hour: Int32(hour())), lastAttempt: attempt(profileId),
                    misses: misses(profileId))
    }

    /// For the diagnostics log: how many of the last answer's 3 lines passed the checks, nil without an answer.
    @ObservationIgnored private(set) var lastPassed: Int?

    /// For the diagnostics log: the occasion on the day the last answer was written for (an id, "newyear"), nil on other days.
    @ObservationIgnored private(set) var lastOccasion: String?

    /// The time of day Home shows now.
    func slotNow() -> HomeGreetingSlot { ai.slotAtHour(hour: Int32(hour())) }

    /// Why a visit has nothing to ask for [profileId] (shared HomeGreetingSchedule.idleReason).
    func idleReason(profileId: String) -> String {
        ai.greetingIdleReason(cached: setFor(profileId, day: today(), lang: lang), today: today(), lang: lang,
                              currentSlot: slotNow())
    }

    /// True in the evening, when a visit also writes the next day's lines.
    func writesNextDay() -> Bool { ai.nextDayAt(today: today(), hour: Int32(hour())) != nil }

    /// Why a visit doesn't ask for [profileId]'s next day, or nil to ask (shared nextDaySkip).
    func nextDaySkip(profileId: String) -> String? {
        ai.nextDaySkip(cached: greetings[profileId]?.kotlin, ahead: ahead[profileId]?.kotlin, today: today(), lang: lang,
                       misses: misses(profileId), nextTries: value(Self.nextTriesKey, profileId))
    }

    /// Generates (or refreshes the upcoming slots of) today's greetings from [cues], asking [model] at most once.
    func generateIfNeeded(profileId: String, cues: HomeGreetingPrompt.SlotCues,
                          model: any OnDeviceTextModel) async -> Outcome {
        lastPassed = nil
        lastOccasion = nil
        let date = now()
        let today = today(date)
        let lang = lang
        let slot = ai.slotAtHour(hour: Int32(hour(date)))
        let existing = setFor(profileId, day: today, lang: lang)
        let fp = cues.fingerprint()
        let misses = misses(profileId)
        guard ai.shouldAsk(cached: existing, today: today, lang: lang, currentSlot: slot, cuesFingerprint: fp,
                           lastAttempt: attempt(profileId), misses: misses) else { return .alreadyReady }
        let avoid = ai.recentHistory(raw: defaults.string(forKey: Self.historyKey(lang)) ?? "", today: today)
        let candidate: DailyHomeGreetings?
        let dated = ai.todayCues(cues: cues, today: dayFor(today, lang: lang), currentSlot: slot, existing: existing)
        switch await ask(model, profileId: profileId, day: today, lang: lang, cues: dated, avoid: avoid) {
        case .refused(let outcome): return outcome
        case .answered(let lines): candidate = lines
        }

        setValue(ai.attemptValue(day: today, lang: lang, cuesFingerprint: fp), Self.attemptsKey, profileId)

        // The slot on screen as the answer lands: the hour may have turned while the model wrote.
        let slotNow = slotNow()
        // Lines already there for past slots and the one on screen stay; upcoming ones refresh, missing ones fill.
        let stored = candidate.map { ai.merged(existing: existing, fresh: $0, currentSlot: slotNow, cuesFingerprint: fp) }
        setValue(ai.missesAfter(misses: misses, stored: stored ?? existing, today: today, lang: lang,
                                currentSlot: slotNow), Self.missesKey, profileId)
        guard let stored else { return .unusable }

        let merged = StoredHomeGreetings(stored)
        save(merged)
        record(merged, lang: lang)
        return .generated
    }

    /// Writes tomorrow's three lines, in the evening and once today's own are settled (else .alreadyReady, asking
    /// nothing): tomorrow's weekday, [cues] read as they will stand by then, and nothing today's lines already say
    /// (Android generateNextDay).
    func generateNextDay(profileId: String, cues: HomeGreetingPrompt.SlotCues,
                         model: any OnDeviceTextModel) async -> Outcome {
        lastPassed = nil
        lastOccasion = nil
        let date = now()
        let today = today(date)
        let lang = lang
        guard let nextDay = ai.nextDayAt(today: today, hour: Int32(hour(date)))?.int64Value,
              nextDaySkip(profileId: profileId) == nil else { return .alreadyReady }
        let avoid = ai.nextDayAvoid(raw: defaults.string(forKey: Self.historyKey(lang)) ?? "", today: today)
        let dated = ai.nextDayCues(cues: cues, nextDay: dayFor(nextDay, lang: lang))
        switch await ask(model, profileId: profileId, day: nextDay, lang: lang, cues: dated, avoid: avoid) {
        case .refused(let outcome): return outcome
        case .answered(nil):
            setValue(ai.missesAfterNextDay(misses: misses(profileId), today: today, lang: lang), Self.missesKey, profileId)
            setValue(ai.nextTriesAfter(nextTries: value(Self.nextTriesKey, profileId), nextDay: nextDay, lang: lang),
                     Self.nextTriesKey, profileId)
            return .unusable
        case .answered(let lines?):
            let set = StoredHomeGreetings(lines)
            ahead[profileId] = set
            if let data = try? JSONEncoder().encode(ahead) { defaults.set(data, forKey: Self.aheadKey) }
            record(set, lang: lang)
            return .generated
        }
    }

    /// What the model said: it didn't answer, or its lines (nil when they weren't usable).
    private enum Answer { case refused(Outcome), answered(DailyHomeGreetings?) }

    /// What the lines of [day] may know about it (Friday, the start of spring, a holiday), where this device is
    /// (YOI-227; shared HomeGreetingCalendar).
    private func dayFor(_ day: Int64, lang: String) -> HomeGreetingDay {
        ai.greetingDay(day: day, localeTag: lang, zoneId: timeZone().identifier)
    }

    /// One ask for the lines of [day] ([cues] say what is special about it), checked.
    private func ask(_ model: any OnDeviceTextModel, profileId: String, day: Int64, lang: String,
                     cues: HomeGreetingPrompt.SlotCues, avoid: [String]) async -> Answer {
        lastOccasion = cues.day?.occasion?.id
        switch await model.greetings(
            instructions: ai.greetingInstructionsFor(cues: cues, localeTag: lang),
            prompt: ai.greetingUserPrompt(cues: cues, localeTag: lang, avoidRecent: avoid),
            temperature: Double(ai.greetingTemperature), maxTokens: Int(ai.greetingMaxOutputTokens)) {
        case .value(let slots):
            lastPassed = Int(ai.passedGreetings(morning: slots.morning, afternoon: slots.afternoon, evening: slots.evening,
                                                localeTag: lang, cues: cues, avoidRecent: avoid))
            return .answered(ai.validateGreetings(morning: slots.morning, afternoon: slots.afternoon,
                                                  evening: slots.evening, day: day, localeTag: lang,
                                                  profileId: profileId, cues: cues, avoidRecent: avoid))
        case .unsupported:
            let prompt = ai.greetingPlainPrompt(cues: cues, localeTag: lang, avoidRecent: avoid)
            switch await model.text(prompt, temperature: Double(ai.greetingTemperature),
                                    maxTokens: Int(ai.greetingMaxOutputTokens)) {
            case .text(let answer):
                lastPassed = Int(ai.passedInAnswer(answer: answer, localeTag: lang, cues: cues, avoidRecent: avoid))
                return .answered(ai.parseGreetings(answer: answer, day: day, localeTag: lang, profileId: profileId,
                                                   cues: cues, avoidRecent: avoid))
            case .busy: return .refused(.busy)
            case .failed: return .refused(.failed)
            }
        case .busy: return .refused(.busy)
        case .failed: return .refused(.failed)
        }
    }

    private func record(_ g: StoredHomeGreetings, lang: String) {
        if let history = ai.recordHistory(raw: defaults.string(forKey: Self.historyKey(lang)) ?? "", today: g.day,
                                          phrases: [g.morning, g.afternoon, g.evening].compactMap { $0 }) {
            defaults.set(history, forKey: Self.historyKey(lang))
        }
    }

    /// Clears every cached greeting and the phrase history (tests, data reset).
    func clear() {
        greetings = [:]
        ahead = [:]
        defaults.removeObject(forKey: Self.greetingsKey)
        defaults.removeObject(forKey: Self.aheadKey)
        defaults.removeObject(forKey: Self.nextTriesKey)
        defaults.removeObject(forKey: Self.attemptsKey)
        defaults.removeObject(forKey: Self.missesKey)
        for l in ["en", "zh"] { defaults.removeObject(forKey: Self.historyKey(l)) }
    }

    private func attempt(_ profileId: String) -> String? { value(Self.attemptsKey, profileId) }

    private func misses(_ profileId: String) -> String? { value(Self.missesKey, profileId) }

    private func value(_ key: String, _ profileId: String) -> String? {
        (defaults.dictionary(forKey: key) as? [String: String])?[profileId]
    }

    private func setValue(_ value: String?, _ key: String, _ profileId: String) {
        var all = defaults.dictionary(forKey: key) as? [String: String] ?? [:]
        all[profileId] = value
        defaults.set(all, forKey: key)
    }

    private func save(_ g: StoredHomeGreetings) {
        greetings[g.profileId] = g
        if let data = try? JSONEncoder().encode(greetings) { defaults.set(data, forKey: Self.greetingsKey) }
    }

    #if DEBUG
    /// Screenshots: a day's greetings written straight in (`-greetingDemo`).
    func demoSave(_ g: StoredHomeGreetings) { save(g) }
    #endif
}
