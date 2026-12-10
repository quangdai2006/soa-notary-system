package com.vku.soa.contract.transport;

import java.io.IOException;
import java.io.Serializable;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.rmi.server.RMIServerSocketFactory;
import java.util.Objects;

public class CustomRMIServerSocketFactory implements RMIServerSocketFactory, Serializable {
    private static final long serialVersionUID = 1L;

    private final boolean enableGzip;

    public CustomRMIServerSocketFactory(boolean enableGzip) {
        this.enableGzip = enableGzip;
    }

    @Override
    public ServerSocket createServerSocket(int port) throws IOException {
        return new ServerSocket(port, 50, InetAddress.getByName("0.0.0.0")) {
            @Override
            public Socket accept() throws IOException {
                Socket accepted = super.accept();
                accepted.setTcpNoDelay(true);
                return enableGzip ? new GzipSocket(accepted) : accepted;
            }
        };
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof CustomRMIServerSocketFactory that)) return false;
        return enableGzip == that.enableGzip;
    }

    @Override
    public int hashCode() {
        return Objects.hash(enableGzip);
    }
}