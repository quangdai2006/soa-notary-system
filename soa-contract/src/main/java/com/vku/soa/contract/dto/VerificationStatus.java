package com.vku.soa.contract.dto;

public enum VerificationStatus {
    VALID,
    REVOKED,
    PENDING_REVIEW,
    REJECTED,
    NOT_FOUND,
    INVALID_SIGNATURE
}