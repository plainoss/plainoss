import Foundation

public enum L10n {
    public static func string(_ key: String, default fallback: String) -> String {
        Bundle.main.localizedString(forKey: key, value: fallback, table: "Localizable")
    }

    public static func format(_ key: String, default fallback: String, _ args: CVarArg...) -> String {
        let template = string(key, default: fallback)
        return String(format: template, locale: Locale.current, arguments: args)
    }

    public static func plural(_ key: String, count: Int, default fallback: String) -> String {
        let template = string(key, default: fallback)
        return String.localizedStringWithFormat(template, Int64(count))
    }

    public static func pluralWithText(_ key: String, text: String, count: Int, default fallback: String) -> String {
        let template = string(key, default: fallback)
        return String.localizedStringWithFormat(template, text, Int64(count))
    }
}
