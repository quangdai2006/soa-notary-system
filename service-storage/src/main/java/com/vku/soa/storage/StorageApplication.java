package com.vku.soa.storage;

import com.vku.soa.contract.dto.ServiceNodeInfo;
import com.vku.soa.contract.rmi.ServiceBrokerRemote;
import com.vku.soa.contract.rmi.StorageRemote;
import com.vku.soa.storage.repository.StorageRepository;
import com.vku.soa.storage.service.StorageServiceImpl;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;

public class StorageApplication {
    public static void main(String[] args) {
        try {
            String brokerHost = args.length >= 1 ? args[0] : "172.30.192.1";
            int brokerPort = args.length >= 2 ? Integer.parseInt(args[1]) : 1099;
            String serviceHost = args.length >= 3 ? args[2] : "172.30.207.163";
            int servicePort = args.length >= 4 ? Integer.parseInt(args[3]) : 2002;
            String nodeId = args.length >= 5 ? args[4] : "storage-node-1";

            System.setProperty("java.rmi.server.hostname", serviceHost);

            Path dataDir = Paths.get(System.getProperty("user.home"), "soa-notary-data", nodeId);
            StorageRepository repo = new StorageRepository(nodeId, dataDir);
            StorageServiceImpl service = new StorageServiceImpl(servicePort, nodeId, repo);

            Registry registry = LocateRegistry.getRegistry(brokerHost, brokerPort);
            ServiceBrokerRemote broker = (ServiceBrokerRemote) registry.lookup("ServiceBroker");

            ServiceNodeInfo nodeInfo = new ServiceNodeInfo(
                    StorageRemote.SERVICE_NAME, nodeId, serviceHost, servicePort
            );
            broker.registerService(nodeInfo, service);

            System.out.println("==========================================================");
            System.out.println("  SERVICE-STORAGE ONLINE (" + nodeId + ") [GZIP SOCKET]");
            System.out.println("  Endpoint : " + serviceHost + ":" + servicePort);
            System.out.println("  Vault    : " + dataDir.resolve("storage_vault"));
            System.out.println("  Broker   : " + brokerHost + ":" + brokerPort);
            System.out.println("==========================================================");

            Thread.currentThread().join();
        } catch (Exception e) {
            System.err.println("[FATAL] StorageApplication loi khoi dong: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        }
    }
}