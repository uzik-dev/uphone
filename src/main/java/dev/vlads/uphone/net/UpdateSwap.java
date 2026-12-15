package dev.vlads.uphone.net;

import com.google.gson.Gson;
import dev.vlads.uphone.UPhone;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;

/**
 * Puts a verified jar in the place of the running one once the game has ended. The running jar is locked on Windows, so
 * nothing is swapped while the game is up: a shutdown hook starts a separate process that waits for this one to be gone,
 * moves the old jar aside, moves the new one in, and moves the old one back if that fails. The old jar is never lost: the
 * worst that happens is that the swap does not happen, and the next start of the game tries again ({@link #rearm}).
 *
 * <p>Nothing here has been tried against a launcher that kills the processes a game started: if one does, the swap does
 * not happen and the marker stays, so it is tried again at the next start.
 */
public final class UpdateSwap {
    /** What is waiting: the jar being replaced, the verified jar, where it goes, its version, and the SHA-256 of the verified jar. */
    public static final class Pending {
        public String old = "", staged = "", dest = "", version = "", sha256 = "";
    }

    private static boolean armed;

    private UpdateSwap() {
    }

    static Path marker() {
        return FabricLoader.getInstance().getConfigDir().resolve("uphone-update.json");
    }

    static Path folder() {
        return FabricLoader.getInstance().getConfigDir().resolve("uphone-update");
    }

    public static Pending read() {
        try {
            if (!Files.exists(marker())) return null;
            Pending p = new Gson().fromJson(Files.readString(marker()), Pending.class);
            return p == null || p.old == null || p.staged == null || p.dest == null || p.version == null || p.sha256 == null ? null : p;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    static void write(Pending p) throws IOException {
        UPhone.write(marker(), new Gson().toJson(p));
    }

    /** Forgets what was waiting and deletes the staged jar. */
    public static void clear() {
        Pending p = read();
        try {
            if (p != null) Files.deleteIfExists(Path.of(p.staged));
            Files.deleteIfExists(marker());
        } catch (IOException | RuntimeException e) {
            UPhone.LOG.debug("Could not clear the staged update", e);
        }
    }

    /** At the start of the game: an update that was staged and not yet put in is armed again; one that was is cleaned up. */
    public static void rearm(String current) {
        Pending p = read();
        if (p == null) return;
        try {
            if (p.sha256.matches("[0-9a-f]{64}") && UpdateRules.newer(p.version, current) && Files.isRegularFile(Path.of(p.staged)) && Files.isRegularFile(Path.of(p.old))) {
                arm();
            } else {
                clear();
            }
        } catch (RuntimeException e) {
            clear();
        }
    }

    /** The swap will run when the game ends. Once is enough. */
    static synchronized void arm() {
        if (armed) return;
        armed = true;
        Runtime.getRuntime().addShutdownHook(new Thread(UpdateSwap::launch, "UPhone update swap"));
    }

    /** Runs in the shutdown hook: the marker is read again, so an update that was cancelled meanwhile is not applied. */
    private static void launch() {
        Pending p = read();
        if (p == null) return;
        try {
            Path old = Path.of(p.old), staged = Path.of(p.staged), dest = Path.of(p.dest);
            if (!Files.isRegularFile(old) || !Files.isRegularFile(staged)) return;
            // The new jar goes next to the old one and nowhere else; and the hash is the one of the jar that was verified.
            Path folder = old.toAbsolutePath().normalize().getParent();
            if (folder == null || !folder.equals(dest.toAbsolutePath().normalize().getParent())) return;
            if (!p.sha256.matches("[0-9a-f]{64}")) return;
            long pid = ProcessHandle.current().pid();
            ProcessBuilder builder;
            if (System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win")) {
                String encoded = Base64.getEncoder().encodeToString(windowsScript(pid, old, staged, dest, p.sha256).getBytes(StandardCharsets.UTF_16LE));
                builder = new ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
                        "-ExecutionPolicy", "Bypass", "-EncodedCommand", encoded);
            } else {
                builder = new ProcessBuilder("sh", "-c", unixScript(pid, old, staged, dest, p.sha256));
            }
            builder.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        } catch (IOException | RuntimeException e) {
            // Nothing can be done at this point of the shutdown: the marker stays and the next start tries again.
        }
    }

    /** The SHA-256 of the bytes, in lower-case hex. */
    static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // every Java has SHA-256
        }
    }

    /**
     * A PowerShell single-quoted string. PowerShell reads the typographic quotes U+2018 to U+201B as quotes too, so each of
     * them is doubled like the ASCII one.
     */
    static String quote(Path path) {
        return "'" + path.toAbsolutePath().toString().replaceAll("['‘’‚‛]", "$0$0") + "'";
    }

    /**
     * The script for Windows: wait for the game to end, check the staged jar against the hash in the marker, copy it next to
     * the old one as {@code .tmp} (not a jar name), and only then move old to {@code .old} and the copy in: the two renames are
     * the only time neither jar is installed. On failure the half-done new jar is removed and the old one comes back. A
     * {@code .jar.old} left behind means the old one could not be put back: the Software Update screen says what to do.
     */
    static String windowsScript(long pid, Path old, Path staged, Path dest, String sha) {
        return String.join("\n", List.of(
                "$ErrorActionPreference = 'Stop'",
                "$old = " + quote(old) + "; $new = " + quote(staged) + "; $dest = " + quote(dest) + "; $sha = '" + sha + "'",
                "$bak = $old + '.old'; $tmp = $dest + '.tmp'",
                "try { Wait-Process -Id " + pid + " -Timeout 120 -ErrorAction SilentlyContinue } catch { }",
                "try { if ((Get-FileHash -LiteralPath $new -Algorithm SHA256).Hash -ne $sha) { exit 3 } } catch { exit 3 }",
                "try {",
                "  Copy-Item -LiteralPath $new -Destination $tmp -Force",
                "  if ((Get-Item -LiteralPath $tmp).Length -ne (Get-Item -LiteralPath $new).Length -or (Get-FileHash -LiteralPath $tmp -Algorithm SHA256).Hash -ne $sha) { throw 'copy' }",
                "} catch { Remove-Item -LiteralPath $tmp -Force -ErrorAction SilentlyContinue; exit 4 }",
                "$moved = $false",
                "for ($i = 0; $i -lt 60 -and -not $moved; $i++) {",
                "  try { Move-Item -LiteralPath $old -Destination $bak -Force; $moved = $true } catch { Start-Sleep -Milliseconds 1000 }",
                "}",
                "if (-not $moved) { Remove-Item -LiteralPath $tmp -Force -ErrorAction SilentlyContinue; exit 1 }",
                "$done = $false",
                "try { Move-Item -LiteralPath $tmp -Destination $dest -Force; $done = $true } catch { }",
                "if (-not $done) {",
                "  Remove-Item -LiteralPath $dest -Force -ErrorAction SilentlyContinue",
                "  for ($i = 0; $i -lt 10; $i++) { try { Move-Item -LiteralPath $bak -Destination $old -Force; break } catch { Start-Sleep -Milliseconds 500 } }",
                "  Remove-Item -LiteralPath $tmp -Force -ErrorAction SilentlyContinue",
                "  exit 2",
                "}",
                "Remove-Item -LiteralPath $bak -Force -ErrorAction SilentlyContinue",
                "Remove-Item -LiteralPath $new -Force -ErrorAction SilentlyContinue",
                "Remove-Item -LiteralPath (Join-Path (Split-Path $new) '..\\uphone-update.json') -Force -ErrorAction SilentlyContinue"));
    }

    /** A shell single-quoted string. (The shell knows no quotes but the ASCII one.) */
    static String shellQuote(Path path) {
        return "'" + path.toAbsolutePath().toString().replace("'", "'\\''") + "'";
    }

    /** The same for the others: wait, check the hash, copy to {@code .tmp}, move old aside and the copy in, put the old one back on failure. */
    static String unixScript(long pid, Path old, Path staged, Path dest, String sha) {
        return String.join("\n", List.of(
                "old=" + shellQuote(old) + "; new=" + shellQuote(staged) + "; dest=" + shellQuote(dest) + "; sha='" + sha + "'",
                "bak=\"$old.old\"; tmp=\"$dest.tmp\"",
                "hash() { (sha256sum \"$1\" 2>/dev/null || shasum -a 256 \"$1\") | cut -d' ' -f1; }",
                "n=0; while kill -0 " + pid + " 2>/dev/null && [ $n -lt 120 ]; do sleep 1; n=$((n+1)); done",
                "[ \"$(hash \"$new\")\" = \"$sha\" ] || exit 3",
                "cp -f \"$new\" \"$tmp\" && [ \"$(wc -c < \"$tmp\")\" = \"$(wc -c < \"$new\")\" ] && [ \"$(hash \"$tmp\")\" = \"$sha\" ] || { rm -f \"$tmp\"; exit 4; }",
                "mv -f \"$old\" \"$bak\" || { rm -f \"$tmp\"; exit 1; }",
                "if mv -f \"$tmp\" \"$dest\"; then",
                "  rm -f \"$bak\" \"$new\" \"$(dirname \"$new\")/../uphone-update.json\"",
                "else",
                "  rm -f \"$dest\" \"$tmp\"; mv -f \"$bak\" \"$old\"; exit 2",
                "fi"));
    }
}
