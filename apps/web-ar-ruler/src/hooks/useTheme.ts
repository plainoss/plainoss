import { useState, useEffect, useCallback } from "react";

export type ThemePref = "system" | "dark" | "light";
export type ResolvedTheme = "dark" | "light";

const THEME_KEY = "plainoss-theme";

function readStoredTheme(): ThemePref {
  if (typeof window === "undefined") return "system";
  try {
    const saved = localStorage.getItem(THEME_KEY);
    return saved === "dark" || saved === "light" ? saved : "system";
  } catch {
    return "system";
  }
}

function getSystemTheme(): ResolvedTheme {
  if (typeof window === "undefined" || !window.matchMedia) return "dark";
  return window.matchMedia("(prefers-color-scheme: light)").matches
    ? "light"
    : "dark";
}

function syncDocumentTheme(pref: ThemePref, resolved: ResolvedTheme): void {
  if (typeof document === "undefined") return;
  if (pref === "system") {
    document.documentElement.removeAttribute("data-theme");
  } else {
    document.documentElement.setAttribute("data-theme", pref);
  }

  const csMeta = document.querySelector<HTMLMetaElement>(
    'meta[name="color-scheme"]',
  );
  if (csMeta) {
    csMeta.content = pref === "system" ? "light dark" : pref;
  }

  let tcMeta = document.querySelector<HTMLMetaElement>(
    'meta[name="theme-color"]',
  );
  if (!tcMeta) {
    tcMeta = document.createElement("meta");
    tcMeta.name = "theme-color";
    document.head.appendChild(tcMeta);
  }
  tcMeta.content = resolved === "dark" ? "#09090b" : "#f6f6f3";
}

export function useTheme(): {
  themePref: ThemePref;
  resolvedTheme: ResolvedTheme;
  toggleTheme: () => void;
  setThemePref: (pref: ThemePref) => void;
} {
  const [themePref, setThemePref] = useState<ThemePref>(readStoredTheme);
  const [systemTheme, setSystemTheme] = useState<ResolvedTheme>(getSystemTheme);

  const resolvedTheme: ResolvedTheme =
    themePref === "system" ? systemTheme : themePref;

  useEffect(() => {
    syncDocumentTheme(themePref, resolvedTheme);
    try {
      if (themePref === "system") {
        localStorage.removeItem(THEME_KEY);
      } else {
        localStorage.setItem(THEME_KEY, themePref);
      }
    } catch {
      // Ignore storage errors
    }
  }, [themePref, resolvedTheme]);

  useEffect(() => {
    if (typeof window === "undefined" || !window.matchMedia) return;
    const mq = window.matchMedia("(prefers-color-scheme: light)");
    const onChange = (event: MediaQueryListEvent) => {
      setSystemTheme(event.matches ? "light" : "dark");
    };
    mq.addEventListener?.("change", onChange);
    return () => mq.removeEventListener?.("change", onChange);
  }, []);

  useEffect(() => {
    const onStorage = (event: StorageEvent) => {
      if (event.key !== THEME_KEY) return;
      setThemePref(
        event.newValue === "light" || event.newValue === "dark"
          ? event.newValue
          : "system",
      );
    };
    window.addEventListener("storage", onStorage);
    return () => window.removeEventListener("storage", onStorage);
  }, []);

  const toggleTheme = useCallback(() => {
    setThemePref((prev) =>
      prev === "system" ? "dark" : prev === "dark" ? "light" : "system",
    );
  }, []);

  return { themePref, resolvedTheme, toggleTheme, setThemePref };
}
