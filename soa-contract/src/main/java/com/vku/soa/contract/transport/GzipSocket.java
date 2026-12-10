package com.vku.soa.contract.transport;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.SocketException;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

public class GzipSocket extends Socket {
    private final Socket delegate;
    private GZIPInputStream gzipIn;
    private GZIPOutputStream gzipOut;

    public GzipSocket(Socket delegate) {
        this.delegate = delegate;
    }

    @Override
    public synchronized InputStream getInputStream() throws IOException {
        if (gzipIn == null) {
            gzipIn = new GZIPInputStream(delegate.getInputStream());
        }
        return gzipIn;
    }

    @Override
    public synchronized OutputStream getOutputStream() throws IOException {
        if (gzipOut == null) {
            gzipOut = new GZIPOutputStream(delegate.getOutputStream(), true);
            gzipOut.flush();
        }
        return gzipOut;
    }

    @Override public InetAddress getInetAddress() { return delegate.getInetAddress(); }
    @Override public InetAddress getLocalAddress() { return delegate.getLocalAddress(); }
    @Override public int getPort() { return delegate.getPort(); }
    @Override public int getLocalPort() { return delegate.getLocalPort(); }
    @Override public SocketAddress getRemoteSocketAddress() { return delegate.getRemoteSocketAddress(); }
    @Override public SocketAddress getLocalSocketAddress() { return delegate.getLocalSocketAddress(); }
    @Override public void setSoTimeout(int timeout) throws SocketException { delegate.setSoTimeout(timeout); }
    @Override public int getSoTimeout() throws SocketException { return delegate.getSoTimeout(); }
    @Override public void setTcpNoDelay(boolean on) throws SocketException { delegate.setTcpNoDelay(on); }
    @Override public boolean getTcpNoDelay() throws SocketException { return delegate.getTcpNoDelay(); }
    @Override public boolean isClosed() { return delegate.isClosed(); }
    @Override public boolean isConnected() { return delegate.isConnected(); }

    @Override
    public synchronized void close() throws IOException {
        try {
            if (gzipOut != null) gzipOut.finish();
        } catch (IOException ignored) {
        } finally {
            delegate.close();
        }
    }
}