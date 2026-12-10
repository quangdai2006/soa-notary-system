package com.vku.soa.contract.rmi;

import com.vku.soa.contract.dto.NotaryReceiptDTO;
import com.vku.soa.contract.exception.SagaStepException;
import java.rmi.RemoteException;

public interface NotaryRemote extends PingableServiceRemote {
    String SERVICE_NAME = "service-notary";

    NotaryReceiptDTO signAndRecord(String txId, String correlationId, String docId,
                                   String fileName, String author, String sha256Hex,
                                   String storageNodeId, boolean simulateFailure)
            throws RemoteException, SagaStepException;

    NotaryReceiptDTO verifySignature(String sha256Hex, String correlationId) throws RemoteException;
}