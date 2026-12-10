package com.vku.soa.contract.rmi;

import com.vku.soa.contract.dto.DocumentPayloadDTO;
import com.vku.soa.contract.dto.StorageResultDTO;
import com.vku.soa.contract.exception.SagaStepException;
import java.rmi.RemoteException;

public interface StorageRemote extends PingableServiceRemote, CompensatableRemote {
    String SERVICE_NAME = "service-storage";

    StorageResultDTO storeFile(DocumentPayloadDTO payload) throws RemoteException, SagaStepException;
}