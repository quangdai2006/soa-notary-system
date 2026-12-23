package com.vku.soa.client.core.http;

import com.vku.soa.contract.dto.ApiErrorDTO;

public class ApiException extends Exception {
    private static final long serialVersionUID = 1L;

    private final int statusCode;
    private final ApiErrorDTO error;

    public ApiException(int statusCode, ApiErrorDTO error) {
        super(buildMessage(statusCode, error));
        this.statusCode = statusCode;
        this.error = error;
    }

    public ApiException(int statusCode, String rawMessage, String correlationId) {
        super("HTTP " + statusCode + (rawMessage != null && !rawMessage.isBlank() ? ": " + rawMessage : ""));
        this.statusCode = statusCode;
        this.error = new ApiErrorDTO("HTTP_" + statusCode, rawMessage, correlationId, null, null);
    }

    private static String buildMessage(int statusCode, ApiErrorDTO err) {
        if (err == null) {
            return "HTTP " + statusCode;
        }
        String code = err.getErrorCode() != null ? err.getErrorCode() : "ERROR";
        String msg = err.getMessage() != null ? err.getMessage() : "";
        String cid = err.getCorrelationId() != null ? " [cid=" + err.getCorrelationId() + "]" : "";
        return "HTTP " + statusCode + " (" + code + "): " + msg + cid;
    }

    public int getStatusCode() { return statusCode; }
    public ApiErrorDTO getError() { return error; }
    public String getErrorCode() { return error != null ? error.getErrorCode() : "HTTP_" + statusCode; }
    public String getCorrelationId() { return error != null ? error.getCorrelationId() : null; }
}