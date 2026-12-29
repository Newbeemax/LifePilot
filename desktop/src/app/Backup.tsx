import { useRef, useState } from "react";
import { isRecord, request } from "../platform/ipc";
import { useLanguage } from "../shared/language";
import "./backup.css";

/** Block edits while the native desktop previews or replaces a workspace. */
export function Backup({ onSessionExpired }: { onSessionExpired: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null);
  const { locale, text } = useLanguage();
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState("");
  const restored = result === "restored";
  const labels: Record<string, string> = {
    saved: text(
      "已保存并校验加密备份。请将恢复口令另行保管。",
      "Encrypted backup saved and verified. Keep the passphrase separately.",
    ),
    restored: text(
      "恢复成功。请重新登录以载入资料。",
      "Workspace restored. Sign in again to load your data.",
    ),
    exists: text(
      "该文件已存在，请另选文件名。",
      "That file already exists. Choose another name.",
    ),
    conflict: text(
      "资料库不匹配或内容已变动。换机请用同名账户，在空资料库中恢复。",
      "Workspace mismatch or data changed. On a new PC, use the same username and an empty workspace.",
    ),
    write_failed: text(
      "无法导出。请检查保存位置、剩余空间与备份大小。",
      "Export failed. Check the destination, free space and backup size.",
    ),
    restore_failed: text(
      "恢复未完成。请检查口令、账户、文件版本、完整性及磁盘空间。",
      "Restore failed. Check the passphrase, account, file version, integrity and free space.",
    ),
    unavailable: text(
      "请在安装版中使用此功能。若连接中断，请重新登录核对资料。",
      "Use the installed app. If disconnected, sign in again to check your data.",
    ),
  };
  async function start(mode: "export" | "restore") {
    setBusy(true);
    setResult("");
    try {
      const reply = await request("transfer", { mode, locale });
      const status = isRecord(reply) ? reply.status : null;
      setResult(
        status === "cancelled"
          ? ""
          : typeof status === "string" && Object.hasOwn(labels, status)
            ? status
            : "unavailable",
      );
    } catch (error) {
      if (
        error instanceof Error &&
        ["UNAUTHENTICATED", "FORBIDDEN"].includes(error.message)
      )
        onSessionExpired();
      else setResult("unavailable");
    } finally {
      setBusy(false);
    }
  }
  return (
    <>
      <button
        type="button"
        className="lp-backup-open"
        aria-haspopup="dialog"
        onClick={() => {
          setResult("");
          dialog.current?.showModal();
        }}
      >
        {text("备份", "Backup")}
      </button>
      <dialog
        ref={dialog}
        className="lp-backup"
        aria-labelledby="lp-backup-title"
        onCancel={(e) => {
          if (busy || restored) e.preventDefault();
        }}
      >
        <h2 id="lp-backup-title">{text("备份与恢复", "Backup and restore")}</h2>
        <p>
          {text(
            "将已保存的任务、计划、成果和偏好导出为一个加密文件。登录密码和设备授权不会迁移。",
            "Save tasks, plans, outcomes and preferences to one encrypted file. Login credentials and device permissions stay on this PC.",
          )}
        </p>
        <p>
          {text(
            "换机时，请先用相同用户名登录空资料库。预览后确认才会替换数据。",
            "On a new PC, sign in to an empty workspace with the same username. Review the backup before confirming replacement.",
          )}
        </p>
        <p role="status">
          {busy
            ? text(
                "请在 LifePilot 本机窗口中继续…",
                "Continue in the LifePilot desktop dialog…",
              )
            : labels[result]}
        </p>
        <footer>
          {restored ? (
            <button className="lp-primary" onClick={() => window.location.reload()}>
              {text("重新登录", "Sign in again")}
            </button>
          ) : (
            <>
              <button disabled={busy} onClick={() => dialog.current?.close()}>
                {text("关闭", "Close")}
              </button>
              <button disabled={busy} onClick={() => void start("restore")}>
                {text("预览恢复", "Preview restore")}
              </button>
              <button
                className="lp-primary"
                disabled={busy}
                onClick={() => void start("export")}
              >
                {text("导出备份", "Export backup")}
              </button>
            </>
          )}
        </footer>
      </dialog>
    </>
  );
}
