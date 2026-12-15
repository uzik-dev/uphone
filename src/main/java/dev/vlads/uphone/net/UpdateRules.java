package dev.vlads.uphone.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * What decides whether an update is taken: the signature, the version, the game version, the place it comes from. No
 * game classes here, so that it can be tried alone. Nothing is taken on trust: a release is looked at only through these.
 *
 * <p>Formats, the same in tools/make_update_key.py and tools/sign_release.py: the public key is the raw 32 bytes in base64
 * (one line of {@code assets/uphone/update_key.txt}, lines with # are notes); a signature is the raw 64 bytes of Ed25519
 * over the whole jar; a release holds {@code uphone-VERSION-mcGAME.jar} and {@code uphone-VERSION-mcGAME.jar.sig}.
 */
public final class UpdateRules {
    public static final String REPO = "uzik-dev/uphone";
    /** The biggest jar taken, and the length of a signature. */
    public static final long JAR_MAX = 60L << 20;
    public static final int SIGNATURE = 64, KEY = 32;
    /** The DER prefix that makes 32 raw bytes an Ed25519 public key the JDK reads. */
    private static final byte[] X509_PREFIX = HexFormat.of().parseHex("302a300506032b6570032100");

    private UpdateRules() {
    }

    // ---- versions ----

    /** The version as numbers, or null when it is not plain dotted digits (a "-beta" is never taken for an update). */
    public static int[] version(String text) {
        if (text == null) return null;
        String t = text.strip();
        if (t.startsWith("v") || t.startsWith("V")) t = t.substring(1);
        if (!t.matches("\\d{1,6}(\\.\\d{1,6}){0,3}")) return null;
        String[] parts = t.split("\\.");
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) out[i] = Integer.parseInt(parts[i]);
        return out;
    }

    public static int compare(int[] a, int[] b) {
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length ? a[i] : 0, y = i < b.length ? b[i] : 0;
            if (x != y) return Integer.compare(x, y);
        }
        return 0;
    }

    /** True when {@code candidate} is a real version and higher than {@code current}; an unreadable current counts as none. */
    public static boolean newer(String candidate, String current) {
        int[] c = version(candidate), now = version(current);
        return c != null && now != null && compare(c, now) > 0;
    }

    /** Whether a Fabric range such as ">=26.3 <26.4", "26.3.x", "~26.3", "26.3" or "*" takes this game version. */
    public static boolean fits(String range, String game) {
        int[] g = version(game);
        if (range == null || g == null) return false;
        for (String token : range.strip().split("\\s+")) {
            if (token.isEmpty() || !holds(token, g)) return false;
        }
        return !range.isBlank();
    }

    private static boolean holds(String token, int[] g) {
        if (token.equals("*") || token.equalsIgnoreCase("x")) return true;
        String op = token.startsWith(">=") || token.startsWith("<=") ? token.substring(0, 2)
                : token.startsWith(">") || token.startsWith("<") || token.startsWith("=") || token.startsWith("~") ? token.substring(0, 1) : "";
        String rest = token.substring(op.length());
        if (rest.matches("\\d+(\\.\\d+)*(\\.[xX*])")) { // 26.3.x: the same up to the x
            String[] have = rest.substring(0, rest.length() - 2).split("\\.");
            int[] prefix = new int[have.length];
            for (int i = 0; i < have.length; i++) prefix[i] = Integer.parseInt(have[i]);
            if (g.length < prefix.length) return false;
            for (int i = 0; i < prefix.length; i++) if (g[i] != prefix[i]) return false;
            return op.isEmpty() || op.equals("=");
        }
        int[] v = version(rest);
        if (v == null) return false;
        int c = compare(g, v);
        return switch (op) {
            case ">=" -> c >= 0;
            case "<=" -> c <= 0;
            case ">" -> c > 0;
            case "<" -> c < 0;
            case "~" -> c >= 0 && v.length >= 2 && g.length >= 2 && g[0] == v[0] && g[1] == v[1]
                    || c >= 0 && v.length == 1 && g[0] == v[0];
            default -> c == 0; // "=" or none
        };
    }

    // ---- the key and the signature ----

    /** The key from the text of the key file, or null while there is none (comments and blanks only) or it is not 32 bytes. */
    public static byte[] key(String file) {
        if (file == null) return null;
        for (String line : file.split("\\R")) {
            String t = line.strip();
            if (t.isEmpty() || t.startsWith("#")) continue;
            try {
                byte[] raw = Base64.getDecoder().decode(t);
                return raw.length == KEY ? raw : null;
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
        return null;
    }

    /** True only when {@code signature} is a good Ed25519 signature of {@code message} by the holder of {@code key}. */
    public static boolean verify(byte[] key, byte[] signature, byte[] message) {
        if (key == null || key.length != KEY || signature == null || signature.length != SIGNATURE || message == null) return false;
        try {
            byte[] der = new byte[X509_PREFIX.length + KEY];
            System.arraycopy(X509_PREFIX, 0, der, 0, X509_PREFIX.length);
            System.arraycopy(key, 0, der, X509_PREFIX.length, KEY);
            PublicKey pub = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(der));
            Signature check = Signature.getInstance("Ed25519");
            check.initVerify(pub);
            check.update(message);
            return check.verify(signature);
        } catch (GeneralSecurityException | RuntimeException e) {
            return false;
        }
    }

    // ---- the release ----

    private static final Pattern JAR = Pattern.compile("uphone-(\\d{1,6}(?:\\.\\d{1,6}){1,3})-mc(\\d{1,6}(?:\\.\\d{1,6}){0,3})\\.jar");

    public static String jarName(String version, String game) {
        return "uphone-" + version + "-mc" + game + ".jar";
    }

    /** The version in the name of a release jar made for this game version, or null when the name is anything else. */
    public static String assetVersion(String name, String game) {
        if (name == null || game == null) return null;
        var m = JAR.matcher(name);
        return m.matches() && m.group(2).equals(game) ? m.group(1) : null;
    }

    /** A release file comes from GitHub's release downloads of this one repository, and nowhere else. */
    public static boolean assetUrl(String url) {
        try {
            URI u = URI.create(url);
            return "https".equals(u.getScheme()) && "github.com".equals(u.getHost()) && u.getUserInfo() == null && u.getPort() == -1
                    && u.getPath() != null && u.getPath().startsWith("/" + REPO + "/releases/download/") && !u.getPath().contains("..");
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Where a redirect may lead: GitHub's own file hosts, over https. */
    public static boolean hopAllowed(URI u) {
        String host = u.getHost();
        return "https".equals(u.getScheme()) && host != null && u.getUserInfo() == null && u.getPort() == -1
                && (host.equals("github.com") || host.endsWith(".githubusercontent.com"));
    }

    /** What a jar says about itself in fabric.mod.json: its id, its version and the game versions it asks for. */
    public record Meta(String id, String version, List<String> game) {
    }

    /** Reads fabric.mod.json out of the jar's bytes; null when there is none or it is not as it should be. */
    public static Meta meta(byte[] jar) {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(jar))) {
            for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
                if (!e.getName().equals("fabric.mod.json")) continue;
                byte[] data = zip.readNBytes(1 << 20);
                JsonObject o = JsonParser.parseString(new String(data, StandardCharsets.UTF_8)).getAsJsonObject();
                List<String> game = new ArrayList<>();
                if (o.has("depends") && o.getAsJsonObject("depends").has("minecraft")) {
                    JsonElement m = o.getAsJsonObject("depends").get("minecraft");
                    if (m.isJsonArray()) for (JsonElement x : (JsonArray) m) game.add(x.getAsString());
                    else game.add(m.getAsString());
                }
                return new Meta(o.get("id").getAsString(), o.get("version").getAsString(), game);
            }
        } catch (IOException | RuntimeException ex) {
            return null;
        }
        return null;
    }

    /** "ok" when the jar is this mod, is the version the release said, is newer than the one running and takes this game; else why not. */
    public static String judge(Meta meta, String promised, String current, String game) {
        if (meta == null || !"uphone".equals(meta.id())) return "notmod";
        if (!meta.version().equals(promised)) return "version";
        if (!newer(meta.version(), current)) return "old";
        for (String range : meta.game()) if (fits(range, game)) return "ok";
        return "game";
    }
}
