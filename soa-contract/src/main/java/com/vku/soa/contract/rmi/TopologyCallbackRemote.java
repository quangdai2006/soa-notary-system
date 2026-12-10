package com.vku.soa.contract.rmi;

import com.vku.soa.contract.dto.ServiceNodeInfo;
import java.rmi.Remote;
import java.rmi.RemoteException;

public interface TopologyCallbackRemote extends Remote {
    void onTopologyChanged(ServiceNodeInfo nodeInfo, String eventType) throws RemoteException;
}