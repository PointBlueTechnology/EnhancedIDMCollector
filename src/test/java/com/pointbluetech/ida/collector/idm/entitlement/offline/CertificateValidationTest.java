/*
 * Copyright (C) 2026 Pointblue Technology LLC.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.pointbluetech.ida.collector.idm.entitlement.offline;

import com.netiq.daas.common.DaaSException;
import com.pointbluetech.ida.collector.idm.entitlement.Collector;
import com.pointbluetech.ida.fulfillment.Config;
import org.codehaus.jettison.json.JSONArray;
import org.codehaus.jettison.json.JSONObject;

import javax.naming.ldap.LdapContext;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.file.Files;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.util.Base64;

/**
 * Checks opt-in LDAPS certificate validation (issue #3) without a directory.
 *
 * <p>Makes two throwaway certificates for {@code localhost} with {@code keytool}, runs
 * a minimal LDAPS server that answers a simple bind, and connects through
 * {@link Collector#getLdapCtx} with validation off and on. Exits non-zero if any
 * check fails.</p>
 */
public class CertificateValidationTest {

    private static final String PASS = "changeit";
    private static int failures = 0;

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("certvalidation").toFile();
        File serverKs = keystore(dir, "server");
        File otherKs = keystore(dir, "other");
        Certificate serverCert = certificate(serverKs);
        Certificate otherCert = certificate(otherKs);

        String bareBase64 = Base64.getEncoder().encodeToString(serverCert.getEncoded());
        String pem = "-----BEGIN CERTIFICATE-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(serverCert.getEncoded())
                + "\n-----END CERTIFICATE-----\n";
        // How Identity Governance stores it: one line, spaces for line breaks.
        String igOneLine = pem.trim().replace('\n', ' ');
        String other = Base64.getEncoder().encodeToString(otherCert.getEncoded());

        int port = startServer(serverKs);

        expectOk("validation off (any issuer)", "localhost", port, true, null);
        // Java's LDAPS client checks the host name even with validation off, as
        // earlier releases did: off accepts any issuer, not any name.
        expectFail("validation off, name not in the certificate", "127.0.0.1", port, true, null, "Error getting LdapCtx");
        expectOk("validation on, Server Certificate as bare Base64", "localhost", port, false, bareBase64);
        expectOk("validation on, Server Certificate as PEM", "localhost", port, false, pem);
        expectOk("validation on, Server Certificate as IG stores it (one line)", "localhost", port, false, igOneLine);
        expectFail("validation on, no Server Certificate (Java trust store)", "localhost", port, false, null, "did not validate");
        expectFail("validation on, another certificate", "localhost", port, false, other, "did not validate");
        expectFail("validation on, right certificate, name not in it", "127.0.0.1", port, false, bareBase64, "did not validate");
        expectFail("validation on, unreadable Server Certificate", "localhost", port, false, "not a certificate!", "Cannot read the Server Certificate");

        // A server whose certificate a CA issued, as eDirectory's are (the tree's
        // Organizational CA). Identity Governance fills in the server's own certificate.
        File caKs = keystore(dir, "ca", "CN=Test Organizational CA", "bc:c");
        File issuedKs = issued(dir, caKs);
        int issuedPort = startServer(issuedKs);
        KeyStore issuedStore = load(issuedKs);
        Certificate leaf = issuedStore.getCertificateChain("issued")[0];
        String leafB64 = Base64.getEncoder().encodeToString(leaf.getEncoded());
        String caB64 = Base64.getEncoder().encodeToString(certificate(caKs).getEncoded());
        expectOk("CA-issued: Server Certificate is the server's own", "localhost", issuedPort, false, leafB64);
        expectOk("CA-issued: Server Certificate is the CA", "localhost", issuedPort, false, caB64);
        expectFail("CA-issued: Server Certificate is another CA", "localhost", issuedPort, false, other, "did not validate");

        // Fulfillment template values.
        check("fulfillment: off when not set", !config(null, null).isValidateCertificate());
        check("fulfillment: on with 1", config("1", null).isValidateCertificate());
        check("fulfillment: off with 0", !config("0", null).isValidateCertificate());
        check("fulfillment: reads security-certificate", bareBase64.equals(config("1", bareBase64).getSecurityCertificate()));

        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void expectOk(String name, String host, int port, boolean trustAll, String cert) {
        try {
            LdapContext ctx = Collector.getLdapCtx(host, "cn=admin", "secret", true, port, trustAll, cert);
            ctx.close();
            check(name, true);
        } catch (Exception e) {
            System.out.println("    " + e.getMessage());
            check(name, false);
        }
    }

    private static void expectFail(String name, String host, int port, boolean trustAll, String cert, String message) {
        try {
            LdapContext ctx = Collector.getLdapCtx(host, "cn=admin", "secret", true, port, trustAll, cert);
            ctx.close();
            System.out.println("    connected, but should not have");
            check(name, false);
        } catch (DaaSException e) {
            boolean ok = e.getMessage() != null && e.getMessage().contains(message);
            System.out.println("    " + e.getMessage());
            check(name, ok);
        } catch (Exception e) {
            System.out.println("    " + e);
            check(name, false);
        }
    }

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) {
            failures++;
        }
    }

    private static Config config(String validate, String cert) throws Exception {
        JSONArray parms = new JSONArray();
        parms.put(new JSONObject().put("name", "server").put("value", "localhost"));
        parms.put(new JSONObject().put("name", "port").put("value", "636"));
        if (validate != null) {
            parms.put(new JSONObject().put("name", "validate-certificate").put("value", validate));
        }
        if (cert != null) {
            parms.put(new JSONObject().put("name", "security-certificate").put("value", cert));
        }
        return new Config(new JSONObject().put("service-parms", parms));
    }

    private static File keystore(File dir, String alias) throws Exception {
        return keystore(dir, alias, "CN=localhost", "SAN=dns:localhost");
    }

    private static File keystore(File dir, String alias, String dname, String ext) throws Exception {
        File ks = new File(dir, alias + ".p12");
        keytool("-genkeypair", "-alias", alias, "-keyalg", "RSA", "-keysize", "2048",
                "-dname", dname, "-ext", ext, "-validity", "2",
                "-storetype", "PKCS12", "-keystore", ks.getPath(), "-storepass", PASS, "-keypass", PASS);
        return ks;
    }

    /** A keystore for localhost whose certificate the CA in {@code caKs} issued, with the chain. */
    private static File issued(File dir, File caKs) throws Exception {
        File ks = keystore(dir, "issued");
        File csr = new File(dir, "issued.csr");
        File crt = new File(dir, "issued.crt");
        File caCrt = new File(dir, "ca.crt");
        keytool("-certreq", "-alias", "issued", "-keystore", ks.getPath(), "-storepass", PASS, "-file", csr.getPath());
        keytool("-gencert", "-alias", "ca", "-keystore", caKs.getPath(), "-storepass", PASS, "-infile", csr.getPath(),
                "-outfile", crt.getPath(), "-ext", "SAN=dns:localhost", "-validity", "2", "-rfc");
        keytool("-exportcert", "-alias", "ca", "-keystore", caKs.getPath(), "-storepass", PASS, "-file", caCrt.getPath(), "-rfc");
        keytool("-importcert", "-noprompt", "-alias", "ca", "-keystore", ks.getPath(), "-storepass", PASS, "-file", caCrt.getPath());
        keytool("-importcert", "-alias", "issued", "-keystore", ks.getPath(), "-storepass", PASS, "-file", crt.getPath());
        return ks;
    }

    private static void keytool(String... args) throws Exception {
        String[] cmd = new String[args.length + 1];
        cmd[0] = System.getProperty("java.home") + File.separator + "bin" + File.separator + "keytool";
        System.arraycopy(args, 0, cmd, 1, args.length);
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes());
        if (p.waitFor() != 0) {
            throw new IllegalStateException("keytool " + args[0] + " failed: " + out);
        }
    }

    private static Certificate certificate(File ks) throws Exception {
        KeyStore store = load(ks);
        return store.getCertificate(store.aliases().nextElement());
    }

    private static KeyStore load(File ks) throws Exception {
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (InputStream in = new FileInputStream(ks)) {
            store.load(in, PASS.toCharArray());
        }
        return store;
    }

    /** A TLS server that answers every LDAP bind with success and ignores the rest. */
    private static int startServer(File ks) throws Exception {
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(load(ks), PASS.toCharArray());
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), null, null);
        SSLServerSocket server = (SSLServerSocket) ctx.getServerSocketFactory().createServerSocket(0);
        Thread t = new Thread(() -> {
            while (true) {
                try {
                    Socket s = server.accept();
                    Thread c = new Thread(() -> serve(s));
                    c.setDaemon(true);
                    c.start();
                } catch (Exception e) {
                    return;
                }
            }
        });
        t.setDaemon(true);
        t.start();
        return server.getLocalPort();
    }

    private static void serve(Socket s) {
        try (Socket socket = s) {
            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();
            while (true) {
                if (in.read() != 0x30) {          // LDAPMessage SEQUENCE
                    return;
                }
                byte[] body = in.readNBytes(length(in));
                // messageID INTEGER, then the protocol op tag.
                int idLen = body[1];
                int id = 0;
                for (int i = 0; i < idLen; i++) {
                    id = (id << 8) | (body[2 + i] & 0xff);
                }
                int op = body[2 + idLen] & 0xff;
                if (op == 0x60) {                 // BindRequest -> BindResponse success
                    out.write(new byte[]{0x30, 0x0c, 0x02, 0x01, (byte) id,
                            0x61, 0x07, 0x0a, 0x01, 0x00, 0x04, 0x00, 0x04, 0x00});
                    out.flush();
                } else if (op == 0x42) {          // UnbindRequest
                    return;
                }
            }
        } catch (Exception e) {
            // the client hung up, or the handshake failed: both expected here
        }
    }

    private static int length(InputStream in) throws Exception {
        int b = in.read();
        if ((b & 0x80) == 0) {
            return b;
        }
        int n = b & 0x7f;
        int len = 0;
        for (int i = 0; i < n; i++) {
            len = (len << 8) | in.read();
        }
        return len;
    }
}
