package com.vku.soa.gateway.rmi;

import com.vku.soa.contract.dto.ServiceNodeInfo;
import com.vku.soa.contract.rmi.ServiceBrokerRemote;
import com.vku.soa.contract.rmi.TopologyCallbackRemote;

import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.time.Instant;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

public class TopologyManager extends UnicastRemoteObject implements TopologyCallbackRemote {
    private static final long serialVersionUID = 1L;
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    public static class TopologyEvent {
        public String timestamp;
        public String eventType;
        public String serviceName;
        public String nodeId;
        public String endpoint;
        public String status;
    }

    private final ServiceBrokerRemote broker;
    private final Map<String, ServiceNodeInfo> nodeCache = new ConcurrentHashMap<>();
    private final ConcurrentLinkedDeque<TopologyEvent> eventHistory = new ConcurrentLinkedDeque<>();

    public TopologyManager(String gatewayId, ServiceBrokerRemote broker) throws RemoteException {
        super(0);
        this.broker = broker;
        syncFromBroker();
        broker.registerTopologyCallback(gatewayId, this);
    }

    public final void syncFromBroker() {
        try {
            List<ServiceNodeInfo> nodes = broker.listAllNodes();
            nodeCache.clear();
            for (ServiceNodeInfo n : nodes) {
                nodeCache.put(n.getNodeId(), n);
            }
        } catch (RemoteException e) {
            System.err.println("[WARN] Khong the dong bo danh sach node tu Broker: " + e.getMessage());
        }
    }

    @Override
    public void onTopologyChanged(ServiceNodeInfo nodeInfo, String eventType) throws RemoteException {
        nodeCache.put(nodeInfo.getNodeId(), nodeInfo);

        TopologyEvent evt = new TopologyEvent();
        evt.timestamp = Instant.now().toString();
        evt.eventType = eventType;
        evt.serviceName = nodeInfo.getServiceName();
        evt.nodeId = nodeInfo.getNodeId();
        evt.endpoint = nodeInfo.getHost() + ":" + nodeInfo.getPort();
        evt.status = nodeInfo.getStatus();

        eventHistory.addFirst(evt);
        while (eventHistory.size() > 50) {
            eventHistory.removeLast();
        }

        System.out.printf("[%s][RMI-CALLBACK] %s -> %s (%s @ %s:%d)%n",
                LocalTime.now().format(TIME_FMT), eventType, nodeInfo.getNodeId(),
                nodeInfo.getServiceName(), nodeInfo.getHost(), nodeInfo.getPort());
    }

    public List<ServiceNodeInfo> getNodesSnapshot() {
        syncFromBroker();
        return new ArrayList<>(nodeCache.values());
    }

    public List<TopologyEvent> getRecentEvents() {
        return new ArrayList<>(eventHistory);
    }
}