package com.vku.soa.contract.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

public class BatchVerifyRequestDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    public static class Item implements Serializable {
        private static final long serialVersionUID = 1L;

        private String clientRef;
        private String sha256Hex;

        public Item() {}

        public Item(String clientRef, String sha256Hex) {
            this.clientRef = clientRef;
            this.sha256Hex = sha256Hex;
        }

        public String getClientRef() { return clientRef; }
        public void setClientRef(String clientRef) { this.clientRef = clientRef; }
        public String getSha256Hex() { return sha256Hex; }
        public void setSha256Hex(String sha256Hex) { this.sha256Hex = sha256Hex; }
    }

    private List<Item> items = new ArrayList<>();

    public BatchVerifyRequestDTO() {}

    public BatchVerifyRequestDTO(List<Item> items) {
        this.items = items != null ? new ArrayList<>(items) : new ArrayList<>();
    }

    public List<Item> getItems() { return items; }
    public void setItems(List<Item> items) { this.items = items != null ? new ArrayList<>(items) : new ArrayList<>(); }
}
