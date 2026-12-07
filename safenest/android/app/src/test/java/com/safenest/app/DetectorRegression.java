package com.safenest.app;

import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** The Java detector must score exactly like the trainer (tools/detector/golden.mjs) and reject bad models. */
public final class DetectorRegression {
    public static void main(String[] args) throws Exception {
        Path assets = Path.of(args[0]), golden = Path.of(args[1]);
        DetectorModel web, app;
        try (InputStream in = new FileInputStream(assets.resolve("web_model.bin").toFile())) { web = DetectorModel.read(in); }
        try (InputStream in = new FileInputStream(assets.resolve("app_model.bin").toFile())) { app = DetectorModel.read(in); }
        check(web.kind == DetectorModel.KIND_WEB && app.kind == DetectorModel.KIND_APP, "model kinds");
        check(web.reviewThreshold <= web.blockThreshold && app.reviewThreshold <= app.blockThreshold, "threshold order");
        int rows = 0;
        for (String line : Files.readAllLines(golden, StandardCharsets.UTF_8)) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] c = line.split("\t", -1);
            List<String> f = c[0].equals("web") ? DetectorModel.domainFeatures(c[1]) : DetectorModel.appFeatures(c[1], c[2]);
            int expectedCount = Integer.parseInt(c[3]);
            double expected = Double.parseDouble(c[4]);
            if (expectedCount < 0) { check(f == null, "rejects " + c[1]); rows++; continue; }
            check(f != null && f.size() == expectedCount, "feature count for " + c[1] + ": " + (f == null ? "null" : f.size()));
            double got = (c[0].equals("web") ? web : app).score(f);
            check(Math.abs(got - expected) < 1e-6, "score for " + c[1] + " expected " + expected + " got " + got);
            rows++;
        }
        check(rows >= 30, "golden rows");
        check("babu88a.com".equals(DetectorModel.registrableDomain("M.Babu88a.COM.")), "registrable domain");
        check("baji999.com.bd".equals(DetectorModel.registrableDomain("x.baji999.com.bd")), "two-part suffix");
        // Corrupt or truncated files are refused, so a bad update can never disable or skew detection silently.
        byte[] bytes = Files.readAllBytes(assets.resolve("web_model.bin"));
        for (int cut : new int[] {0, 10, 27, bytes.length - 1}) {
            boolean refused = false;
            try { DetectorModel.read(new java.io.ByteArrayInputStream(java.util.Arrays.copyOf(bytes, cut))); } catch (java.io.IOException e) { refused = true; }
            check(refused, "truncated model at " + cut);
        }
        byte[] wrong = bytes.clone(); wrong[0] = 'X';
        boolean refused = false;
        try { DetectorModel.read(new java.io.ByteArrayInputStream(wrong)); } catch (java.io.IOException e) { refused = true; }
        check(refused, "bad magic");
        System.out.println("DetectorRegression: " + rows + " golden rows match");
    }

    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
}
