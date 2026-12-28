package app.lifepilot.desktop;

import java.awt.GridLayout;
import java.io.IOException;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import javax.swing.*;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;

/** Set up a local account once, under the desktop lock. Never reclaim an existing store. */
final class FirstRun {
    private FirstRun() {}

    static boolean prepare(Path root) throws Exception {
        Path secrets = root.resolve("secrets");
        if (Files.exists(secrets)) {
            if (!Files.isRegularFile(root.resolve("desktop-token.dpapi"))) throw new IOException("Missing token");
            return true;
        }
        if (Files.exists(root.resolve("mysql")) || Files.exists(root.resolve("store.id"))) {
            throw new IOException("Existing database without account");
        }
        var name = new JTextField("admin", 26);
        var password = new JPasswordField();
        var repeat = new JPasswordField();
        var content = new JPanel(new GridLayout(0, 1, 0, 5));
        content.add(new JLabel("Create a local account  /  创建本机账户"));
        content.add(new JLabel("Username  /  用户名"));
        content.add(name);
        content.add(new JLabel("Password (8–128 characters)  /  密码（8–128 位）"));
        content.add(password);
        content.add(new JLabel("Confirm password  /  确认密码"));
        content.add(repeat);
        while (JOptionPane.showOptionDialog(
                        null,
                        content,
                        "LifePilot",
                        JOptionPane.OK_CANCEL_OPTION,
                        JOptionPane.PLAIN_MESSAGE,
                        null,
                        new String[] {"Create / 创建", "Cancel / 取消"},
                        null)
                == 0) {
            String username = name.getText().strip();
            char[] first = password.getPassword();
            char[] second = repeat.getPassword();
            try {
                if (!username.matches("[a-zA-Z0-9_.-]{1,64}")) {
                    JOptionPane.showMessageDialog(null, "Use 1–64 letters, digits or . _ -  /  用户名仅支持英文字母、数字及 . _ -");
                } else if (first.length < 8
                        || first.length > 128
                        || CharBuffer.wrap(first).chars().allMatch(Character::isWhitespace)
                        || !Arrays.equals(first, second)) {
                    JOptionPane.showMessageDialog(null, "Check password length and confirmation. / 请检查密码长度及两次输入是否一致。");
                } else {
                    create(root, username, first);
                    return true;
                }
            } finally {
                Arrays.fill(first, '\0');
                Arrays.fill(second, '\0');
                password.setText("");
                repeat.setText("");
            }
        }
        return false;
    }

    // Publish the verifier directory last. A cancelled setup cannot overwrite an account.
    static void create(Path root, String username, char[] password) throws Exception {
        var encoder = new Pbkdf2PasswordEncoder(
                "", 16, 600000, Pbkdf2PasswordEncoder.SecretKeyFactoryAlgorithm.PBKDF2WithHmacSHA256);
        String record =
                username + "|" + ZoneId.systemDefault().getId() + "|" + encoder.encode(CharBuffer.wrap(password));
        Path pending = Files.createTempDirectory(root, "setup-");
        Path token = root.resolve("desktop-token.dpapi");
        try {
            Files.writeString(pending.resolve("lifepilot.local-login"), record);
            Files.writeString(pending.resolve("lifepilot.token-sha256"), provision(pending));
            Files.move(
                    pending.resolve("desktop-token.dpapi"), token, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            Files.move(pending, root.resolve("secrets"));
        } finally {
            if (Files.exists(pending)) {
                for (String file :
                        new String[] {"lifepilot.local-login", "lifepilot.token-sha256", "desktop-token.dpapi"}) {
                    Files.deleteIfExists(pending.resolve(file));
                }
                Files.deleteIfExists(pending);
            }
        }
    }

    // The bearer never crosses the command line. Windows DPAPI binds it to this user.
    private static String provision(Path dir) throws Exception {
        String script =
                """
                $ErrorActionPreference='Stop'
                Add-Type -AssemblyName System.Security
                $raw=New-Object byte[] 32
                [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($raw)
                $value=[Text.Encoding]::UTF8.GetBytes([BitConverter]::ToString($raw).Replace('-',''))
                $protected=[Security.Cryptography.ProtectedData]::Protect($value,$null,'CurrentUser')
                [IO.File]::WriteAllBytes((Join-Path $PWD 'desktop-token.dpapi'),$protected)
                [Console]::Write([BitConverter]::ToString([Security.Cryptography.SHA256]::Create().ComputeHash($value)).Replace('-',''))
                """;
        var process = new ProcessBuilder(
                        "C:\\Windows\\System32\\WindowsPowerShell\\v1.0\\powershell.exe",
                        "-NoProfile",
                        "-NonInteractive",
                        "-NoLogo",
                        "-Command",
                        script)
                .directory(dir.toFile())
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
        if (!process.waitFor(25, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IOException("Credential timeout");
        }
        String hash = new String(process.getInputStream().readAllBytes(), StandardCharsets.US_ASCII);
        if (process.exitValue() != 0 || !hash.matches("[0-9A-F]{64}")) throw new IOException("Credential failure");
        return hash;
    }
}
