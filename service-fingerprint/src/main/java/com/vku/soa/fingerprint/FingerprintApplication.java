package com.vku.soa.fingerprint;

import com.vku.soa.contract.dto.ServiceNodeInfo;
import com.vku.soa.contract.rmi.FingerprintRemote;
import com.vku.soa.contract.rmi.ServiceBrokerRemote;
import com.vku.soa.fingerprint.repository.FingerprintRepository;
import com.vku.soa.fingerprint.service.FingerprintServiceImpl;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;

public class FingerprintApplication {
    public static void main(String[] args) {
        try {
            String brokerHost = args.length >= 1 ? args[0] : "172.30.192.1";
            int brokerPort = args.length >= 2 ? Integer.parseInt(args[1]) : 1099;
            String serviceHost = args.length >= 3 ? args[2] : "172.30.207.163";
            int servicePort = args.length >= 4 ? Integer.parseInt(args[3]) : 2001;
            String nodeId = args.length >= 5 ? args[4] : "fp-node-1";

            System.setProperty("java.rmi.server.hostname", serviceHost);

            Path dataDir = Paths.get(System.getProperty("user.home"), "soa-notary-data", nodeId);
            FingerprintRepository repo = new FingerprintRepository(dataDir);
            FingerprintServiceImpl service = new FingerprintServiceImpl(servicePort, nodeId, repo);

            Registry registry = LocateRegistry.getRegistry(brokerHost, brokerPort);
            ServiceBrokerRemote broker = (ServiceBrokerRemote) registry.lookup("ServiceBroker");

            ServiceNodeInfo nodeInfo = new ServiceNodeInfo(
                    FingerprintRemote.SERVICE_NAME, nodeId, serviceHost, servicePort
            );
            broker.registerService(nodeInfo, service);

            System.out.println("==========================================================");
            System.out.println("  SERVICE-FINGERPRINT ONLINE (" + nodeId + ")");
            System.out.println("  Endpoint : " + serviceHost + ":" + servicePort);
            System.out.println("  SQLite   : " + dataDir.resolve("index.db"));
            System.out.println("  Broker   : " + brokerHost + ":" + brokerPort);
            System.out.println("==========================================================");

            Thread.currentThread().join();
        } catch (Exception e) {
            System.err.println("[FATAL] FingerprintApplication loi khoi dong: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        }
    }
}