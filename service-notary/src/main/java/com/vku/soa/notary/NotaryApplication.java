package com.vku.soa.notary;

import com.vku.soa.contract.dto.ServiceNodeInfo;
import com.vku.soa.contract.rmi.NotaryRemote;
import com.vku.soa.contract.rmi.ServiceBrokerRemote;
import com.vku.soa.notary.crypto.RsaCryptoManager;
import com.vku.soa.notary.repository.NotaryRepository;
import com.vku.soa.notary.service.NotaryServiceImpl;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;

public class NotaryApplication {
    public static void main(String[] args) {
        try {
            String brokerHost = args.length >= 1 ? args[0] : "172.30.192.1";
            int brokerPort = args.length >= 2 ? Integer.parseInt(args[1]) : 1099;
            String serviceHost = args.length >= 3 ? args[2] : "172.30.207.163";
            int servicePort = args.length >= 4 ? Integer.parseInt(args[3]) : 2003;
            String nodeId = args.length >= 5 ? args[4] : "notary-node-1";

            System.setProperty("java.rmi.server.hostname", serviceHost);

            Path dataDir = Paths.get(System.getProperty("user.home"), "soa-notary-data", nodeId);
            RsaCryptoManager crypto = new RsaCryptoManager(dataDir.resolve("keys"));
            NotaryRepository repo = new NotaryRepository(dataDir);
            NotaryServiceImpl service = new NotaryServiceImpl(servicePort, nodeId, crypto, repo);

            Registry registry = LocateRegistry.getRegistry(brokerHost, brokerPort);
            ServiceBrokerRemote broker = (ServiceBrokerRemote) registry.lookup("ServiceBroker");

            ServiceNodeInfo nodeInfo = new ServiceNodeInfo(
                    NotaryRemote.SERVICE_NAME, nodeId, serviceHost, servicePort
            );
            broker.registerService(nodeInfo, service);

            System.out.println("==========================================================");
            System.out.println("  SERVICE-NOTARY ONLINE (" + nodeId + ") [RSA-2048]");
            System.out.println("  Endpoint : " + serviceHost + ":" + servicePort);
            System.out.println("  Ledger   : " + dataDir.resolve("ledger.db"));
            System.out.println("  Broker   : " + brokerHost + ":" + brokerPort);
            System.out.println("==========================================================");

            Thread.currentThread().join();
        } catch (Exception e) {
            System.err.println("[FATAL] NotaryApplication loi khoi dong: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        }
    }
}