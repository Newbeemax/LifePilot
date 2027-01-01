package app.lifepilot.adapters.ai.openai;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import tools.jackson.databind.ObjectMapper;

/** Device only. Never included in workspace exports, process arguments or IPC. */
final class CredentialVault {
    record Session(String client, String subject, String access, String refresh, long expires, String scope) {
        Session disconnected() {
            return new Session(client, subject, "", "", 0, "");
        }

        @Override
        public String toString() {
            return "[protected connection]";
        }
    }

    private final ObjectMapper json;

    CredentialVault(ObjectMapper json) {
        this.json = json;
    }

    private Path path(String name) throws IOException {
        var base = System.getenv("LIFEPILOT_RUNTIME_DIR");
        if (base == null || !Path.of(base).isAbsolute()) throw new IOException();
        return Path.of(base, name);
    }

    String host() throws IOException {
        var p = path("chatgpt-host.id");
        if (Files.notExists(p)) Files.writeString(p, UUID.randomUUID().toString(), StandardOpenOption.CREATE_NEW);
        return "urn:uuid:" + UUID.fromString(Files.readString(p));
    }

    Session load() throws Exception {
        var p = path("chatgpt.dpapi");
        if (Files.notExists(p)) return null;
        return json.readValue(transform(Files.readAllBytes(p), false), Session.class);
    }

    void save(Session session) throws Exception {
        var p = path("chatgpt.dpapi");
        byte[] encrypted = transform(json.writeValueAsBytes(session), true);
        var temp = Files.createTempFile(p.getParent(), "connection", ".dpapi");
        try {
            Files.write(temp, encrypted);
            Files.move(temp, p, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private byte[] transform(byte[] data, boolean encrypt) throws Exception {
        String script = "$ErrorActionPreference='Stop'; Add-Type -AssemblyName System.Security; "
                + "$b=[Convert]::FromBase64String([Console]::ReadLine()); "
                + "[Console]::Write([Convert]::ToBase64String([Security.Cryptography.ProtectedData]::"
                + (encrypt ? "Protect" : "Unprotect")
                + "($b,$null,'CurrentUser')))";
        var process = new ProcessBuilder(
                        "C:\\Windows\\System32\\WindowsPowerShell\\v1.0\\powershell.exe",
                        "-NoProfile",
                        "-NonInteractive",
                        "-Command",
                        script)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
        try {
            var output = CompletableFuture.supplyAsync(() -> {
                try {
                    return process.getInputStream().readNBytes(131072);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
            try (var writer = process.outputWriter(StandardCharsets.US_ASCII)) {
                writer.write(Base64.getEncoder().encodeToString(data));
                writer.newLine();
            }
            if (!process.waitFor(10, TimeUnit.SECONDS) || process.exitValue() != 0) throw new IOException();
            return Base64.getDecoder().decode(output.get(2, TimeUnit.SECONDS));
        } finally {
            process.destroyForcibly();
        }
    }
}
