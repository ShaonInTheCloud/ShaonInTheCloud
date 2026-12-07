package com.safenest.app;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

/** An IP list signed by the server code (intelligence/src/ips.mjs + core.mjs signSnapshot) verifies on the phone. */
public final class IpListRegression {
    public static void main(String[] args) throws Exception {
        Path dir = Path.of(args[0]);
        byte[] envelope = Files.readAllBytes(dir.resolve("ip_list_from_server.bin"));
        String pem = new String(Files.readAllBytes(dir.resolve("ip_list_from_server.pem")), StandardCharsets.US_ASCII);
        CatalogVerifier.IpSnapshot snapshot = CatalogVerifier.verifyIpList(envelope, pem, 3, Instant.parse("2026-12-07T00:00:01Z"));
        if (snapshot.revision != 4 || snapshot.addresses.size() != 3) throw new AssertionError("server-signed IP list");
        System.out.println("IpListRegression: server-signed IP list verified (" + snapshot.addresses.size() + " addresses)");
    }
}
