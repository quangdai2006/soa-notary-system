package com.vku.soa.contract.dto;

import java.io.Serializable;

public class SseEventDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String event;
    private String id;
    private String timestampIso;
    private String dataJson;

    public SseEventDTO() {}

    public SseEventDTO(String event, String id, String timestampIso, String dataJson) {
        this.event = event;
        this.id = id;
        this.timestampIso = timestampIso;
        this.dataJson = dataJson;
    }

    public String getEvent() { return event; }
    public void setEvent(String event) { this.event = event; }
    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getTimestampIso() { return timestampIso; }
    public void setTimestampIso(String timestampIso) { this.timestampIso = timestampIso; }
    public String getDataJson() { return dataJson; }
    public void setDataJson(String dataJson) { this.dataJson = dataJson; }
}
