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

import javax.net.SocketFactory;
import javax.net.ssl.SSLSocketFactory;
import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;

/**
 * The socket factory JNDI uses for an LDAPS connection that trusts only the
 * template's Server Certificate.
 *
 * <p>JNDI names a socket factory by class and calls its static {@link #getDefault()},
 * so the certificate can't be passed in. {@link Collector#getLdapCtx} sets the
 * factory for the current thread with {@link #use(SSLSocketFactory)} around the
 * {@code InitialLdapContext} constructor, which opens the connection on that
 * thread. Collections running at the same time, each with its own certificate,
 * don't see each other's.</p>
 *
 * <p>JNDI still checks the host name against the certificate on the sockets this
 * factory makes.</p>
 */
public class ValidatingSocketFactory extends SSLSocketFactory {

    private static final ThreadLocal<SSLSocketFactory> CURRENT = new ThreadLocal<>();

    private final SSLSocketFactory delegate;

    private ValidatingSocketFactory(SSLSocketFactory delegate) {
        this.delegate = delegate;
    }

    /** Sets the factory for connections opened on this thread; {@code null} clears it. */
    static void use(SSLSocketFactory factory) {
        if (factory == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(factory);
        }
    }

    /** Called by JNDI. */
    public static SocketFactory getDefault() {
        SSLSocketFactory factory = CURRENT.get();
        if (factory == null) {
            throw new IllegalStateException("No server certificate set for this LDAPS connection");
        }
        return new ValidatingSocketFactory(factory);
    }

    @Override
    public Socket createSocket() throws IOException {
        return delegate.createSocket();
    }

    @Override
    public Socket createSocket(String host, int port) throws IOException {
        return delegate.createSocket(host, port);
    }

    @Override
    public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
        return delegate.createSocket(host, port, localHost, localPort);
    }

    @Override
    public Socket createSocket(InetAddress host, int port) throws IOException {
        return delegate.createSocket(host, port);
    }

    @Override
    public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
        return delegate.createSocket(address, port, localAddress, localPort);
    }

    @Override
    public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
        return delegate.createSocket(s, host, port, autoClose);
    }

    @Override
    public String[] getDefaultCipherSuites() {
        return delegate.getDefaultCipherSuites();
    }

    @Override
    public String[] getSupportedCipherSuites() {
        return delegate.getSupportedCipherSuites();
    }
}
