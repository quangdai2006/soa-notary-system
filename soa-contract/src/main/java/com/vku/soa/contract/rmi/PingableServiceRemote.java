package com.vku.soa.contract.rmi;

import java.rmi.Remote;
import java.rmi.RemoteException;

public interface PingableServiceRemote extends Remote {
    boolean ping() throws RemoteException;
}