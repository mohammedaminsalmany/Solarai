// Solar for iOS 1.0.0 — shares the Daily usage snapshot + last chat with the Solar widgets via
// the app group UserDefaults suite and refreshes WidgetKit timelines after each turn.
import Foundation
import WidgetKit
import SolarCore

enum WidgetSnapshot {
    static let appGroup = "group.app.solar.ios"
    static let usageUsedKey = "usage.used"
    static let usageLimitKey = "usage.limit"
    static let usagePercentKey = "usage.percent"
    static let usageWindowKey = "usage.windowKey"
    static let lastChatKey = "lastChatTitle"

    static func write(usage: DailyQuotaUsage, lastChatTitle: String) {
        guard let defaults = UserDefaults(suiteName: appGroup) else { return }
        defaults.set(usage.used, forKey: usageUsedKey)
        defaults.set(usage.limit, forKey: usageLimitKey)
        defaults.set(usage.usedPercent, forKey: usagePercentKey)
        defaults.set(usage.windowKey, forKey: usageWindowKey)
        defaults.set(lastChatTitle, forKey: lastChatKey)
        WidgetCenter.shared.reloadAllTimelines()
    }
}
