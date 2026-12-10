package com.vku.soa.contract.rmi;

import java.rmi.Remote;
import java.rmi.RemoteException;

public interface CompensatableRemote extends Remote {
    boolean compensate(String txId, String correlationId) throws RemoteException;
}