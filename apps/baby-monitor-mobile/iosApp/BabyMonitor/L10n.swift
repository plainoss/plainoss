import Foundation

/// Type-safe access to canonical strings generated into `Localizable.xcstrings`.
enum L10n {
    static func tr(_ key: String) -> String {
        Bundle.main.localizedString(forKey: key, value: key, table: "Localizable")
    }

    static func tr(_ key: String, _ args: CVarArg...) -> String {
        let format = tr(key)
        return String(format: format, locale: .current, arguments: args)
    }

    static func sentence(_ key: String, _ args: CVarArg...) -> String {
        let format = tr(key)
        let rendered = String(format: format, locale: .current, arguments: args)
        guard let first = rendered.first else { return rendered }
        return String(first).localizedUppercase + rendered.dropFirst()
    }
}
