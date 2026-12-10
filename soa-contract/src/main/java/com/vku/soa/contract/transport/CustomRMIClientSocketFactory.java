package com.vku.soa.contract.transport;

import java.io.IOException;
import java.io.Serializable;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.rmi.server.RMIClientSocketFactory;
import java.util.Objects;

public class CustomRMIClientSocketFactory implements RMIClientSocketFactory, Serializable {
    private static final long serialVersionUID = 1L;

    private final int connectTimeoutMs;
    private final int readTimeoutMs;
    private final boolean enableGzip;

    public CustomRMIClientSocketFactory(int connectTimeoutMs, int readTimeoutMs, boolean enableGzip) {
        this.connectTimeoutMs = connectTimeoutMs;
        this.readTimeoutMs = readTimeoutMs;
        this.enableGzip = enableGzip;
    }

    @Override
    public Socket createSocket(String host, int port) throws IOException {
        Socket rawSocket = new Socket();
        rawSocket.connect(new InetSocketAddress(host, port), connectTimeoutMs);
        rawSocket.setSoTimeout(readTimeoutMs);
        rawSocket.setTcpNoDelay(true);
        return enableGzip ? new GzipSocket(rawSocket) : rawSocket;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof CustomRMIClientSocketFactory that)) return false;
        return connectTimeoutMs == that.connectTimeoutMs
                && readTimeoutMs == that.readTimeoutMs
                && enableGzip == that.enableGzip;
    }

    @Override
    public int hashCode() {
        return Objects.hash(connectTimeoutMs, readTimeoutMs, enableGzip);
    }
}