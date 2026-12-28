import { useLanguage } from "../language";
export function LanguageSwitch() {
  const { en, t, toggle, busy, failed } = useLanguage();
  return (
    <div className="language-choice">
      <button
        type="button"
        className="language-toggle"
        onClick={toggle}
        disabled={busy}
        lang={en ? "zh-CN" : "en-AU"}
      >
        {en ? "中文" : "English"}
      </button>
      {failed && <small role="status">{t("语言设置未保存")}</small>}
    </div>
  );
}
