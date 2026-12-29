package app.lifepilot.desktop.transfer;

import java.awt.GridLayout;
import java.nio.file.*;
import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.concurrent.*;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;

/** Native dialogs keep passphrases and file paths out of IPC, HTTP and browser storage. */
public record TransferDialog(boolean zh) {
    // Confined to the Swing event thread. Quitting must also dismiss modal file and password prompts.
    private static JDialog active;
    private static boolean stopping;

    public static void shutdown() throws Exception {
        if (java.awt.GraphicsEnvironment.isHeadless()) return;
        SwingUtilities.invokeAndWait(() -> {
            stopping = true;
            if (active != null) active.dispose();
        });
    }

    // The WebView belongs to a different process. Keep the modal chooser above it.
    private JDialog anchor() {
        var window = new JDialog();
        window.setAlwaysOnTop(true);
        window.setUndecorated(true);
        window.setSize(1, 1);
        window.setLocationRelativeTo(null);
        window.setVisible(true);
        return window;
    }

    private String text(String en, String cn) {
        return zh ? cn : en;
    }

    private <T> T ui(java.util.function.Function<JDialog, T> call) throws Exception {
        var future = new FutureTask<T>(() -> {
            if (stopping) throw new CancellationException();
            var parent = anchor();
            active = parent;
            try {
                return call.apply(parent);
            } finally {
                active = null;
                parent.dispose();
            }
        });
        SwingUtilities.invokeAndWait(future);
        return future.get();
    }

    Path choose(boolean save) throws Exception {
        return ui(parent -> {
            var chooser = new JFileChooser();
            chooser.setFileFilter(new FileNameExtensionFilter("LifePilot (*.lpb)", "lpb"));
            chooser.setDialogTitle(
                    save ? text("Save encrypted backup", "保存加密备份") : text("Open a LifePilot backup", "打开备份"));
            if (save)
                chooser.setSelectedFile(new java.io.File("LifePilot-"
                        + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".lpb"));
            if ((save ? chooser.showSaveDialog(parent) : chooser.showOpenDialog(parent)) != JFileChooser.APPROVE_OPTION)
                return null;
            Path file = chooser.getSelectedFile().toPath();
            if (save && !file.toString().toLowerCase(Locale.ROOT).endsWith(".lpb"))
                file = file.resolveSibling(file.getFileName() + ".lpb");
            return file;
        });
    }

    char[] phrase(boolean save) throws Exception {
        return ui(parent -> {
            var panel = new JPanel(new GridLayout(0, 1, 0, 6));
            var first = new JPasswordField(30);
            var repeat = new JPasswordField(30);
            panel.add(new JLabel(
                    save
                            ? text(
                                    "Choose a separate recovery passphrase (12–128 characters).",
                                    "设置独立恢复口令（12 至 128 个字符）。")
                            : text("Enter the recovery passphrase for this file.", "请输入此备份的恢复口令。")));
            panel.add(first);
            if (save) {
                panel.add(new JLabel(
                        text("Confirm the passphrase. A lost passphrase cannot be reset.", "再次输入口令。遗失后无法重置。")));
                panel.add(repeat);
            }
            while (JOptionPane.showConfirmDialog(
                            parent, panel, "LifePilot", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE)
                    == JOptionPane.OK_OPTION) {
                var a = first.getPassword();
                var b = repeat.getPassword();
                boolean valid = a.length >= 12
                        && a.length <= 128
                        && java.nio.CharBuffer.wrap(a).chars().anyMatch(ch -> !Character.isWhitespace(ch))
                        && (!save || Arrays.equals(a, b));
                Arrays.fill(b, '\0');
                first.setText("");
                repeat.setText("");
                if (valid) return a;
                Arrays.fill(a, '\0');
                JOptionPane.showMessageDialog(
                        parent,
                        text("Use 12–128 characters and make sure both entries match.", "请输入 12 至 128 个字符，并确认两次输入一致。"));
            }
            return null;
        });
    }

    boolean confirm(PortableData data, Map<String, Integer> counts) throws Exception {
        var when = data.created()
                .atZone(ZoneId.of(data.zone()))
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss VV"));
        var message = text(
                        """
            Backup from %s
            %d tasks · %d plan versions · %d plan items
            %d sessions · %d outcomes

            Replace saved work, reminder history, time zone and preferences?
            Local changes and unsaved drafts will be lost. Sign in again after restore.
            Sensing will be paused and permissions reset.
            """,
                        """
            备份时间  %s
            %d 个任务 · %d 个计划版本 · %d 条排程
            %d 条执行记录 · %d 条成果

            确认替换当前任务、计划、成果、提醒历史、时区和偏好？
            本机改动及未保存草稿将丢失，恢复后需重新登录。
            感知将暂停，设备授权将重置。
            """)
                .formatted(
                        when,
                        counts.get("task"),
                        counts.get("daily_plan"),
                        counts.get("plan_item"),
                        counts.get("task_session"),
                        counts.get("outcome"));
        Object[] choices = {text("Cancel", "取消"), text("Replace workspace", "确认替换")};
        return ui(parent -> JOptionPane.showOptionDialog(
                        parent,
                        message,
                        text("Verified backup", "已校验备份"),
                        JOptionPane.DEFAULT_OPTION,
                        JOptionPane.WARNING_MESSAGE,
                        null,
                        choices,
                        choices[0])
                == 1);
    }
}
