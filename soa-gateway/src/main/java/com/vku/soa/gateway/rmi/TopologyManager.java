package com.vku.soa.gateway.rmi;

import com.vku.soa.contract.dto.ServiceNodeInfo;
import com.vku.soa.contract.dto.TopologyEventDTO;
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
import java.util.function.Consumer;

public class TopologyManager extends UnicastRemoteObject implements TopologyCallbackRemote {
    private static final long serialVersionUID = 1L;
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final ServiceBrokerRemote broker;
    private final Consumer<TopologyEventDTO> onEvent;
    private final Map<String, ServiceNodeInfo> nodeCache = new ConcurrentHashMap<>();
    private final ConcurrentLinkedDeque<TopologyEventDTO> eventHistory = new ConcurrentLinkedDeque<>();

    public TopologyManager(String gatewayId, ServiceBrokerRemote broker, Consumer<TopologyEventDTO> onEvent)
            throws RemoteException {
        super(0);
        this.broker = broker;
        this.onEvent = onEvent;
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

        TopologyEventDTO evt = new TopologyEventDTO(
                Instant.now().toString(),
                eventType,
                nodeInfo.getServiceName(),
                nodeInfo.getNodeId(),
                nodeInfo.getHost() + ":" + nodeInfo.getPort(),
                nodeInfo.getStatus()
        );
        eventHistory.addFirst(evt);
        while (eventHistory.size() > 50) {
            eventHistory.removeLast();
        }
        if (onEvent != null) {
            onEvent.accept(evt);
        }

        System.out.printf("[%s][RMI-CALLBACK] %s -> %s (%s @ %s:%d)%n",
                LocalTime.now().format(TIME_FMT), eventType, nodeInfo.getNodeId(),
                nodeInfo.getServiceName(), nodeInfo.getHost(), nodeInfo.getPort());
    }

    public List<ServiceNodeInfo> getNodesSnapshot() {
        syncFromBroker();
        return new ArrayList<>(nodeCache.values());
    }

    public List<TopologyEventDTO> getRecentEvents() {
        return new ArrayList<>(eventHistory);
    }
}
