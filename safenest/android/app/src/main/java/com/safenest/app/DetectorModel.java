package com.safenest.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * SafeNest's on-device gambling detector: a small logistic-regression model over hashed name features,
 * trained by tools/detector/train.mjs. Runs offline in microseconds; pure Java, no Android dependency
 * (see DetectorRegression, which checks this file against the trainer's golden scores).
 *
 * Only names are scored: a website's registrable domain, an app's package ID and launcher name.
 * Page content, screen text and browsing history are never read.
 */
public final class DetectorModel {
    public static final int KIND_WEB = 1, KIND_APP = 2;

    public final int kind, bits, revision;
    public final float scale, bias, blockThreshold, reviewThreshold;
    private final byte[] weights;

    private DetectorModel(int kind, int bits, float scale, float bias, float block, float review, int revision, byte[] weights) {
        this.kind = kind; this.bits = bits; this.scale = scale; this.bias = bias;
        this.blockThreshold = block; this.reviewThreshold = review; this.revision = revision; this.weights = weights;
    }

    /** Reads the model file written by encodeModel() in tools/detector/features.mjs. */
    public static DetectorModel read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] chunk = new byte[16384];
        for (int n; (n = in.read(chunk)) > 0; ) {
            out.write(chunk, 0, n);
            if (out.size() > (1 << 22) + 64) throw new IOException("Detector model too large");
        }
        ByteBuffer b = ByteBuffer.wrap(out.toByteArray());
        if (b.remaining() < 28 || b.get() != 'S' || b.get() != 'N' || b.get() != 'D' || b.get() != 'M' || b.getShort() != 1)
            throw new IOException("Not a SafeNest detector model");
        int kind = b.get() & 0xff, bits = b.get() & 0xff;
        float scale = b.getFloat(), bias = b.getFloat(), block = b.getFloat(), review = b.getFloat();
        int revision = b.getInt();
        if ((kind != KIND_WEB && kind != KIND_APP) || bits < 10 || bits > 22 || b.remaining() != (1 << bits)
            || !(scale > 0f) || !(block > 0f && block < 1f) || !(review > 0f && review <= block))
            throw new IOException("Corrupt detector model");
        byte[] w = new byte[1 << bits];
        b.get(w);
        return new DetectorModel(kind, bits, scale, bias, block, review, revision, w);
    }

    /** Probability that the features belong to gambling, 0..1. */
    public double score(List<String> features) {
        if (features == null || features.isEmpty()) return 0;
        long sum = 0;
        int mask = (1 << bits) - 1;
        for (String f : features) sum += weights[bucket(f) & mask];
        double z = (double) bias + (double) scale * sum / Math.sqrt(features.size());
        return 1.0 / (1.0 + Math.exp(-z));
    }

    /** FNV-1a 32 over UTF-8, folded; the caller masks it to the table size. */
    static int bucket(String feature) {
        int h = 0x811c9dc5;
        for (byte b : feature.getBytes(StandardCharsets.UTF_8)) { h ^= (b & 0xff); h *= 0x01000193; }
        return h ^ (h >>> 16);
    }

    // ---------------- features (must match tools/detector/features.mjs exactly) ----------------

    private static final Set<String> TWO_PART_SUFFIXES = Set.of(
        "com.bd", "net.bd", "org.bd", "edu.bd", "gov.bd", "ac.bd", "co.uk", "org.uk", "ac.uk", "gov.uk", "co.in", "net.in",
        "org.in", "gov.in", "com.au", "net.au", "org.au", "co.nz", "com.sg", "com.my", "com.ph", "co.za", "com.br", "com.tr",
        "com.pk", "com.np", "co.ke", "com.ng", "com.bn", "co.jp", "ne.jp", "or.jp", "com.cn", "com.hk", "com.tw", "co.kr",
        "com.mx", "com.ar", "co.id", "com.vn", "co.th", "com.ua", "com.eg", "com.sa");
    private static final Set<String> GENERIC_PACKAGE_PARTS = Set.of(
        "com", "org", "net", "io", "app", "apps", "android", "mobile", "client", "free", "pro", "official", "main", "release");
    private static final Pattern HOST_CHARS = Pattern.compile("[a-z0-9.-]+");
    private static final Pattern DIGITS = Pattern.compile("[0-9]+");
    private static final Pattern NOT_ALNUM = Pattern.compile("[^a-z0-9]+");
    private static final Pattern PACKAGE = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)+");
    private static final Pattern PACKAGE_SPLIT = Pattern.compile("[._]+");
    // No UNICODE_CHARACTER_CLASS flag: Android's regex engine rejects it, and \p{L} / \p{N} are Unicode-wide already.
    private static final Pattern LABEL_SPLIT = Pattern.compile("[^\\p{L}\\p{N}]+");

    /** {label, suffix} of a hostname ("m.jeetbuzz-bd.live" -> jeetbuzz-bd, live), or null. */
    public static String[] registrable(String hostname) {
        if (hostname == null) return null;
        String host = hostname.trim().toLowerCase(Locale.ROOT);
        while (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        if (host.length() > 253 || !HOST_CHARS.matcher(host).matches()) return null;
        String[] parts = host.split("\\.", -1);
        if (parts.length < 2) return null;
        boolean allDigits = true;
        for (String p : parts) { if (p.isEmpty()) return null; if (!DIGITS.matcher(p).matches()) allDigits = false; }
        if (allDigits) return null;
        int suffixParts = 1;
        if (parts.length >= 3 && TWO_PART_SUFFIXES.contains(parts[parts.length - 2] + "." + parts[parts.length - 1])) suffixParts = 2;
        if (parts.length <= suffixParts) return null;
        String label = parts[parts.length - 1 - suffixParts];
        if (label.isEmpty() || DIGITS.matcher(parts[parts.length - 1]).matches()) return null;
        String suffix = suffixParts == 2 ? parts[parts.length - 2] + "." + parts[parts.length - 1] : parts[parts.length - 1];
        return new String[] {label, suffix};
    }

    /** "label.suffix" or null: the unit the detector judges and the directory remembers. */
    public static String registrableDomain(String hostname) {
        String[] r = registrable(hostname);
        return r == null ? null : r[0] + "." + r[1];
    }

    private static void grams(String prefix, String text, List<String> out) {
        String s = "^" + text + "$";
        for (int n = 3; n <= 5; n++) for (int i = 0; i + n <= s.length(); i++) out.add(prefix + s.substring(i, i + n));
    }

    private static int count(String s, char lo, char hi) {
        int c = 0;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) >= lo && s.charAt(i) <= hi) c++;
        return c;
    }

    public static List<String> domainFeatures(String hostname) {
        String[] r = registrable(hostname);
        if (r == null) return null;
        String label = r[0];
        List<String> out = new ArrayList<>();
        out.add("bias");
        out.add("t:" + r[1]);
        grams("g:", label, out);
        for (String w : NOT_ALNUM.split(label, -1)) if (w.length() >= 2) out.add("w:" + w);
        out.add("len:" + Math.min(label.length() / 4, 6));
        out.add("dig:" + Math.min(count(label, '0', '9'), 4));
        out.add("hy:" + Math.min(count(label, '-', '-'), 2));
        out.add("xn:" + (label.startsWith("xn--") ? 1 : 0));
        return out;
    }

    public static List<String> appFeatures(String packageName, String appLabel) {
        if (packageName == null || !PACKAGE.matcher(packageName).matches()) return null;
        List<String> out = new ArrayList<>();
        out.add("bias");
        for (String p : PACKAGE_SPLIT.split(packageName.toLowerCase(Locale.ROOT), -1)) {
            if (p.isEmpty() || GENERIC_PACKAGE_PARTS.contains(p)) continue;
            out.add("pw:" + p);
            grams("pg:", p, out);
        }
        String label = appLabel == null ? "" : appLabel.length() > 80 ? appLabel.substring(0, 80) : appLabel;
        for (String w : LABEL_SPLIT.split(label.toLowerCase(Locale.ROOT), -1)) {
            if (w.isEmpty()) continue;
            out.add("lw:" + w);
            if (w.length() >= 3) grams("lg:", w, out);
        }
        return out;
    }
}
