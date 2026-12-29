// Solar for macOS 6.0.0 — Live macOS device diagnostics: battery, CPU, RAM, disk and network.
// Uses real system tools (pmset, vm_stat, sysctl, df, top) — no simulated numbers.
import Foundation

public struct DeviceSnapshot: Sendable {
    public var batteryPercent: Int?
    public var batteryCharging: Bool = false
    public var batteryState: String = "unknown"
    public var cpuPercent: Double?
    public var ramUsedGB: Double?
    public var ramTotalGB: Double?
    public var diskFreeGB: Double?
    public var diskTotalGB: Double?
    public var online: Bool = false
    public var hostName: String = ""
    public var osVersion: String = ""
}

public struct DeviceRow: Sendable, Identifiable, Hashable {
    public var id: String { label }
    public let label: String
    public let value: String

    public init(label: String, value: String) {
        self.label = label
        self.value = value
    }
}

public final class DeviceService: @unchecked Sendable {
    public init() {}

    private func run(_ launchPath: String, _ args: [String]) -> String {
        let process = Process()
        process.executableURL = URL(fileURLWithPath: launchPath)
        process.arguments = args
        let pipe = Pipe()
        process.standardOutput = pipe
        process.standardError = Pipe()
        do {
            try process.run()
            let data = pipe.fileHandleForReading.readDataToEndOfFile()
            process.waitUntilExit()
            return String(data: data, encoding: .utf8) ?? ""
        } catch {
            return ""
        }
    }

    public func snapshot() -> DeviceSnapshot {
        var snap = DeviceSnapshot()
        snap.hostName = ProcessInfo.processInfo.hostName
        snap.osVersion = run("/usr/bin/sw_vers", ["-productVersion"]).trimmingCharacters(in: .whitespacesAndNewlines)

        // Battery — pmset -g batt
        let batt = run("/usr/bin/pmset", ["-g", "batt"])
        if let pctRange = batt.range(of: "\\d+(?=%)", options: .regularExpression) {
            snap.batteryPercent = Int(batt[pctRange])
        }
        snap.batteryCharging = batt.contains("charging") && !batt.contains("discharging")
        if batt.contains("discharging") { snap.batteryState = "discharging" }
        else if batt.contains("charged") { snap.batteryState = "charged" }
        else if batt.contains("charging") { snap.batteryState = "charging" }
        else if batt.contains("AC Power") { snap.batteryState = "AC power" }
        else if batt.isEmpty { snap.batteryState = "no battery" }

        // RAM — sysctl hw.memsize + vm_stat
        let memTotal = Double(run("/usr/sbin/sysctl", ["-n", "hw.memsize"]).trimmingCharacters(in: .whitespacesAndNewlines)) ?? 0
        if memTotal > 0 { snap.ramTotalGB = memTotal / 1_073_741_824.0 }
        let vm = run("/usr/bin/vm_stat", [])
        if let pageSizeRange = vm.range(of: "(?<=page size of )\\d+(?= bytes)", options: .regularExpression),
           let pageSize = Double(vm[pageSizeRange]) {
            func pages(_ label: String) -> Double {
                for line in vm.components(separatedBy: "\n") where line.contains(label) {
                    let digits = line.components(separatedBy: ":").last?.trimmingCharacters(in: CharacterSet(charactersIn: " ."))
                    if let d = digits, let v = Double(d) { return v }
                }
                return 0
            }
            let used = (pages("Pages active") + pages("Pages wired down") + pages("Pages occupied by compressor")) * pageSize
            if used > 0 { snap.ramUsedGB = used / 1_073_741_824.0 }
        }

        // CPU — top -l 1 -n 0 (first sample contains "CPU usage: x% user, y% sys, z% idle")
        let top = run("/usr/bin/top", ["-l", "1", "-n", "0"])
        if let cpuRange = top.range(of: "CPU usage: [\\d.]+% user, [\\d.]+% sys, [\\d.]+% idle", options: .regularExpression) {
            let line = String(top[cpuRange])
            if let idleRange = line.range(of: "(?<=, )[\\d.]+(?=% idle)", options: .regularExpression),
               let idle = Double(line[idleRange]) {
                snap.cpuPercent = max(0, min(100, 100 - idle))
            }
        }

        // Disk — df -k /
        let df = run("/bin/df", ["-k", "/"])
        let dfLines = df.components(separatedBy: "\n")
        if dfLines.count >= 2 {
            let cols = dfLines[1].components(separatedBy: " ").filter { !$0.isEmpty }
            if cols.count >= 4, let total = Double(cols[1]), let avail = Double(cols[3]) {
                snap.diskTotalGB = total * 1024 / 1_073_741_824.0
                snap.diskFreeGB = avail * 1024 / 1_073_741_824.0
            }
        }

        // Network — route to a public host (no data sent) tells us whether an interface is up.
        let route = run("/sbin/route", ["-n", "get", "default"])
        snap.online = route.contains("interface:")
        return snap
    }

    public static func rows(_ snap: DeviceSnapshot) -> [DeviceRow] {
        var rows: [DeviceRow] = []
        if let pct = snap.batteryPercent {
            rows.append(DeviceRow(label: "Battery", value: "\(pct)% · \(snap.batteryState)"))
        } else {
            rows.append(DeviceRow(label: "Battery", value: "No battery (desktop Mac)"))
        }
        if let cpu = snap.cpuPercent {
            rows.append(DeviceRow(label: "CPU", value: String(format: "%.0f%% in use", cpu)))
        } else {
            rows.append(DeviceRow(label: "CPU", value: "Unavailable"))
        }
        if let total = snap.ramTotalGB {
            let used = snap.ramUsedGB ?? 0
            rows.append(DeviceRow(label: "RAM", value: String(format: "%.1f GB used of %.0f GB", used, total)))
        }
        if let total = snap.diskTotalGB, let free = snap.diskFreeGB {
            rows.append(DeviceRow(label: "Disk", value: String(format: "%.1f GB free of %.0f GB", free, total)))
        }
        rows.append(DeviceRow(label: "Network", value: snap.online ? "Connected" : "Offline"))
        rows.append(DeviceRow(label: "macOS", value: snap.osVersion.isEmpty ? "macOS" : "macOS \(snap.osVersion)"))
        rows.append(DeviceRow(label: "Host", value: snap.hostName))
        return rows
    }

    public static func summaryLine(_ snap: DeviceSnapshot) -> String {
        var parts: [String] = []
        if let pct = snap.batteryPercent { parts.append("Battery \(pct)% · \(snap.batteryState)") }
        if let cpu = snap.cpuPercent { parts.append(String(format: "CPU %.0f%%", cpu)) }
        if let total = snap.ramTotalGB, let used = snap.ramUsedGB {
            parts.append(String(format: "RAM %.1f/%.0f GB", used, total))
        }
        if let free = snap.diskFreeGB { parts.append(String(format: "Disk %.1f GB free", free)) }
        parts.append(snap.online ? "Network connected" : "Offline")
        return parts.joined(separator: " · ")
    }
}
