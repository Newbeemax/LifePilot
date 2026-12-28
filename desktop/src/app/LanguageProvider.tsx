import { useEffect, useState, type ReactNode } from "react";
import { DEFAULT_LOCALE, LocaleContext, type Locale } from "../shared/language";
import { request } from "../platform/ipc";

/** Language survives a restart. Preference failures do not prevent offline use. */
export function LanguageProvider({ children }: { children: ReactNode }) {
  const [locale, setLocale] = useState<Locale>(DEFAULT_LOCALE);
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);
  const [chosen, setChosen] = useState(false);
  useEffect(() => {
    if (chosen) return;
    let current = true;
    void request("language", {})
      .then((data) => {
        const value = (data as { value?: unknown })?.value;
        if (current && (value === "zh-CN" || value === "en-AU")) setLocale(value);
      })
      .catch(() => {});
    return () => {
      current = false;
    };
  }, [chosen]);
  useEffect(() => {
    document.documentElement.lang = locale;
  }, [locale]);
  function toggle() {
    if (busy) return;
    const value = locale === "zh-CN" ? "en-AU" : "zh-CN";
    setChosen(true);
    setLocale(value);
    setBusy(true);
    setFailed(false);
    void request("language", { value })
      .catch(() => setFailed(true))
      .finally(() => setBusy(false));
  }
  return (
    <LocaleContext.Provider value={{ locale, busy, failed, toggle }}>
      {children}
    </LocaleContext.Provider>
  );
}
