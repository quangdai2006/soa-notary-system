package com.vku.soa.broker;

import com.vku.soa.broker.config.BrokerConfig;
import com.vku.soa.broker.service.ServiceBrokerImpl;

import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;

public class BrokerApplication {
    public static void main(String[] args) {
        try {
            BrokerConfig config = BrokerConfig.fromArgs(args);

            // Bắt buộc gắn IP thực của card vEthernet (WSL) trước khi khởi tạo RMI Registry
            System.setProperty("java.rmi.server.hostname", config.getHost());

            Registry registry = LocateRegistry.createRegistry(config.getPort());
            ServiceBrokerImpl broker = new ServiceBrokerImpl();
            registry.rebind(BrokerConfig.BIND_NAME, broker);

            System.out.println("==========================================================");
            System.out.println("  SOA SERVICE BROKER (UDDI REGISTRY & HEARTBEAT MONITOR)  ");
            System.out.println("  Host IP   : " + config.getHost());
            System.out.println("  RMI Port  : " + config.getPort());
            System.out.println("  Bind Name : " + BrokerConfig.BIND_NAME);
            System.out.println("  Heartbeat : " + BrokerConfig.HEARTBEAT_INTERVAL_MS + " ms");
            System.out.println("==========================================================");

            Thread.currentThread().join();
        } catch (Exception e) {
            System.err.println("[FATAL] Khong the khoi dong ServiceBroker: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        }
    }
}