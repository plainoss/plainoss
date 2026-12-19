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
}
