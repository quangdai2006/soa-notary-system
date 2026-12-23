package com.vku.soa.client.core.http;

@FunctionalInterface
public interface ProgressListener {
    void onProgress(long bytesTransferred, long totalBytes);
}