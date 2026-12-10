package com.vku.soa.broker.config;

public class BrokerConfig {
    public static final String DEFAULT_HOST = "172.30.192.1";
    public static final int DEFAULT_PORT = 1099;
    public static final String BIND_NAME = "ServiceBroker";
    public static final long HEARTBEAT_INTERVAL_MS = 3000L;

    private final String host;
    private final int port;

    public BrokerConfig(String host, int port) {
        this.host = host;
        this.port = port;
    }

    public static BrokerConfig fromArgs(String[] args) {
        String host = System.getProperty("broker.host", DEFAULT_HOST);
        int port = Integer.parseInt(System.getProperty("broker.port", String.valueOf(DEFAULT_PORT)));
        if (args.length >= 1 && !args[0].isBlank()) {
            host = args[0].trim();
        }
        if (args.length >= 2 && !args[1].isBlank()) {
            port = Integer.parseInt(args[1].trim());
        }
        return new BrokerConfig(host, port);
    }

    public String getHost() { return host; }
    public int getPort() { return port; }
}