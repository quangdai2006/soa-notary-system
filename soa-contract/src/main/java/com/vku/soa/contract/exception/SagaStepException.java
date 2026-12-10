package com.vku.soa.contract.exception;

public class SagaStepException extends Exception {
    private static final long serialVersionUID = 1L;
    private final String errorCode;
    private final int httpStatusHint;

    public SagaStepException(String errorCode, int httpStatusHint, String message) {
        super(message);
        this.errorCode = errorCode;
        this.httpStatusHint = httpStatusHint;
    }

    public String getErrorCode() { return errorCode; }
    public int getHttpStatusHint() { return httpStatusHint; }
}