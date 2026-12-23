package com.vku.soa.contract.rmi;

import com.vku.soa.contract.dto.ServiceNodeInfo;
import java.rmi.Remote;
import java.rmi.RemoteException;
import java.util.List;

public interface ServiceBrokerRemote extends Remote {
    void registerService(ServiceNodeInfo nodeInfo, PingableServiceRemote stub) throws RemoteException;
    PingableServiceRemote lookupService(String serviceName) throws RemoteException;
    PingableServiceRemote lookupServiceById(String serviceName, String nodeId) throws RemoteException;
    List<ServiceNodeInfo> listAllNodes() throws RemoteException;
    void registerTopologyCallback(String gatewayId, TopologyCallbackRemote callback) throws RemoteException;
}
