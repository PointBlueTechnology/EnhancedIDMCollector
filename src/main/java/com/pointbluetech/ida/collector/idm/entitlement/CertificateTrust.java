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

package com.pointbluetech.ida.collector.idm.entitlement;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds the TLS trust for an LDAPS connection whose certificate is validated.
 *
 * <p>The certificate comes from the template's Server Certificate field. It may be
 * one certificate or several (the server's own, or the CA that issued it), as PEM
 * or as bare Base64 of the DER bytes. With no certificate, the Java trust store is
 * used.</p>
 */
public final class CertificateTrust {

    private CertificateTrust() {
    }

    /**
     * Returns a socket factory that trusts only the given certificates, or
     * {@code null} when {@code certificate} is empty (use the Java trust store).
     *
     * @throws GeneralSecurityException if the text holds no readable certificate
     */
    public static SSLSocketFactory socketFactory(String certificate) throws GeneralSecurityException {
        if (certificate == null || certificate.trim().isEmpty()) {
            return null;
        }
        List<Certificate> certs = parse(certificate);
        KeyStore trust = KeyStore.getInstance(KeyStore.getDefaultType());
        try {
            trust.load(null, null);
        } catch (java.io.IOException e) {
            throw new GeneralSecurityException("Cannot create an empty trust store", e);
        }
        for (int i = 0; i < certs.size(); i++) {
            trust.setCertificateEntry("server-certificate-" + i, certs.get(i));
        }
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(trust);
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(null, tmf.getTrustManagers(), null);
        return ctx.getSocketFactory();
    }

    /**
     * Reads one or more X.509 certificates from PEM or bare Base64 (DER).
     *
     * <p>PEM is read by hand rather than by {@code CertificateFactory}, because
     * Identity Governance stores the Server Certificate on one line, with spaces
     * where the line breaks were, which Java's PEM reader rejects.</p>
     */
    public static List<Certificate> parse(String certificate) throws GeneralSecurityException {
        String text = certificate.trim();
        ByteArrayOutputStream der = new ByteArrayOutputStream();
        try {
            if (text.contains("-----BEGIN")) {
                Matcher m = PEM_BLOCK.matcher(text);
                while (m.find()) {
                    der.write(Base64.getMimeDecoder().decode(m.group(1)));
                }
                if (der.size() == 0) {
                    throw new GeneralSecurityException("Server Certificate has no complete BEGIN/END CERTIFICATE block");
                }
            } else {
                der.write(Base64.getMimeDecoder().decode(text));
            }
        } catch (IllegalArgumentException | java.io.IOException e) {
            throw new GeneralSecurityException("Server Certificate is neither PEM nor Base64: " + e.getMessage());
        }
        Collection<? extends Certificate> read = CertificateFactory.getInstance("X.509")
                .generateCertificates(new ByteArrayInputStream(der.toByteArray()));
        if (read.isEmpty()) {
            throw new GeneralSecurityException("Server Certificate holds no certificate");
        }
        return new ArrayList<>(read);
    }

    private static final Pattern PEM_BLOCK =
            Pattern.compile("-----BEGIN CERTIFICATE-----(.*?)-----END CERTIFICATE-----", Pattern.DOTALL);
}
