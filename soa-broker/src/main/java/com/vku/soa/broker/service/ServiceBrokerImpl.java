package com.vku.soa.broker.service;

import com.vku.soa.broker.config.BrokerConfig;
import com.vku.soa.contract.dto.ServiceNodeInfo;
import com.vku.soa.contract.rmi.PingableServiceRemote;
import com.vku.soa.contract.rmi.ServiceBrokerRemote;
import com.vku.soa.contract.rmi.TopologyCallbackRemote;

import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class ServiceBrokerImpl extends UnicastRemoteObject implements ServiceBrokerRemote {
    private static final long serialVersionUID = 1L;
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private static class RegisteredNode {
        final ServiceNodeInfo info;
        volatile PingableServiceRemote stub;

        RegisteredNode(ServiceNodeInfo info, PingableServiceRemote stub) {
            this.info = info;
            this.stub = stub;
        }
    }

    private final Map<String, CopyOnWriteArrayList<RegisteredNode>> registry = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> rrCounters = new ConcurrentHashMap<>();
    private final Map<String, TopologyCallbackRemote> gatewayCallbacks = new ConcurrentHashMap<>();

    private final ScheduledExecutorService heartbeatScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "broker-heartbeat-monitor");
        t.setDaemon(true);
        return t;
    });

    private final ExecutorService callbackExecutor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "broker-callback-notifier");
        t.setDaemon(true);
        return t;
    });

    public ServiceBrokerImpl() throws RemoteException {
        super(0);
        startHeartbeatMonitor();
    }

    @Override
    public void registerService(ServiceNodeInfo nodeInfo, PingableServiceRemote stub) throws RemoteException {
        CopyOnWriteArrayList<RegisteredNode> nodes =
                registry.computeIfAbsent(nodeInfo.getServiceName(), k -> new CopyOnWriteArrayList<>());

        nodeInfo.setStatus("ONLINE");
        nodeInfo.setLastHeartbeatMs(System.currentTimeMillis());

        boolean updated = false;
        for (RegisteredNode existing : nodes) {
            if (existing.info.getNodeId().equals(nodeInfo.getNodeId())) {
                existing.info.setStatus("ONLINE");
                existing.info.setLastHeartbeatMs(System.currentTimeMillis());
                existing.stub = stub;
                updated = true;
                break;
            }
        }
        if (!updated) {
            nodes.add(new RegisteredNode(nodeInfo, stub));
        }

        log(String.format("[REGISTER] %s | nodeId=%s | endpoint=%s:%d -> ONLINE",
                nodeInfo.getServiceName(), nodeInfo.getNodeId(), nodeInfo.getHost(), nodeInfo.getPort()));
        notifyGatewaysAsync(nodeInfo, "NODE_ONLINE");
    }

    @Override
    public PingableServiceRemote lookupService(String serviceName) throws RemoteException {
        List<RegisteredNode> nodes = registry.get(serviceName);
        if (nodes == null || nodes.isEmpty()) {
            return null;
        }

        List<RegisteredNode> onlineNodes = new ArrayList<>();
        for (RegisteredNode node : nodes) {
            if ("ONLINE".equals(node.info.getStatus())) {
                onlineNodes.add(node);
            }
        }

        if (onlineNodes.isEmpty()) {
            return null;
        }

        AtomicInteger counter = rrCounters.computeIfAbsent(serviceName, k -> new AtomicInteger(0));
        int idx = Math.floorMod(counter.getAndIncrement(), onlineNodes.size());
        return onlineNodes.get(idx).stub;
    }

    @Override
    public PingableServiceRemote lookupServiceById(String serviceName, String nodeId) throws RemoteException {
        if (serviceName == null || nodeId == null) {
            return null;
        }
        List<RegisteredNode> nodes = registry.get(serviceName);
        if (nodes == null || nodes.isEmpty()) {
            return null;
        }
        for (RegisteredNode node : nodes) {
            if (nodeId.equals(node.info.getNodeId()) && "ONLINE".equals(node.info.getStatus())) {
                return node.stub;
            }
        }
        return null;
    }

    @Override
    public List<ServiceNodeInfo> listAllNodes() throws RemoteException {
        List<ServiceNodeInfo> snapshot = new ArrayList<>();
        for (CopyOnWriteArrayList<RegisteredNode> nodes : registry.values()) {
            for (RegisteredNode node : nodes) {
                snapshot.add(node.info);
            }
        }
        return snapshot;
    }

    @Override
    public void registerTopologyCallback(String gatewayId, TopologyCallbackRemote callback) throws RemoteException {
        gatewayCallbacks.put(gatewayId, callback);
        log("[CALLBACK] Gateway dang ky nhan su kien Topology: " + gatewayId);
    }

    private void startHeartbeatMonitor() {
        heartbeatScheduler.scheduleAtFixedRate(() -> {
            for (CopyOnWriteArrayList<RegisteredNode> nodes : registry.values()) {
                for (RegisteredNode node : nodes) {
                    if (!"ONLINE".equals(node.info.getStatus())) {
                        continue;
                    }
                    try {
                        boolean alive = node.stub.ping();
                        if (alive) {
                            node.info.setLastHeartbeatMs(System.currentTimeMillis());
                        } else {
                            markNodeDead(node, "ping() tra ve false");
                        }
                    } catch (Exception ex) {
                        markNodeDead(node, ex.getClass().getSimpleName());
                    }
                }
            }
        }, BrokerConfig.HEARTBEAT_INTERVAL_MS, BrokerConfig.HEARTBEAT_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    private void markNodeDead(RegisteredNode node, String reason) {
        if ("DEAD".equals(node.info.getStatus())) {
            return;
        }
        node.info.setStatus("DEAD");
        log(String.format("[HEARTBEAT-FAIL] %s (%s) mat ket noi (%s) -> DEAD",
                node.info.getServiceName(), node.info.getNodeId(), reason));
        notifyGatewaysAsync(node.info, "NODE_DEAD");
    }

    private void notifyGatewaysAsync(ServiceNodeInfo nodeInfo, String eventType) {
        if (gatewayCallbacks.isEmpty()) {
            return;
        }
        for (Map.Entry<String, TopologyCallbackRemote> entry : gatewayCallbacks.entrySet()) {
            String gwId = entry.getKey();
            TopologyCallbackRemote cb = entry.getValue();
            callbackExecutor.submit(() -> {
                try {
                    cb.onTopologyChanged(nodeInfo, eventType);
                } catch (RemoteException e) {
                    log("[CALLBACK-DROP] Go bo Gateway mat ket noi: " + gwId);
                    gatewayCallbacks.remove(gwId);
                }
            });
        }
    }

    private void log(String msg) {
        System.out.println("[" + LocalTime.now().format(TIME_FMT) + "] " + msg);
    }
}
