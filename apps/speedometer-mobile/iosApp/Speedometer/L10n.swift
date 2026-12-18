import Foundation

public enum L10n {
    public static func string(_ key: String, default fallback: String) -> String {
        Bundle.main.localizedString(forKey: key, value: fallback, table: "Localizable")
    }

    public static func format(_ key: String, default fallback: String, _ args: CVarArg...) -> String {
        let template = string(key, default: fallback)
        return String(format: template, locale: Locale.current, arguments: args)
    }
}
