package com.vku.soa.gateway.audit;

import com.vku.soa.contract.dto.AuditEventDTO;
import com.vku.soa.contract.dto.AuditTrailResponseDTO;
import com.vku.soa.contract.dto.ClientRole;
import com.vku.soa.contract.dto.SagaTraceDTO;
import com.vku.soa.gateway.config.GatewayConfig;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class AuditBusinessFormatter {
    private static final Pattern CERT_PATH_PATTERN =
            Pattern.compile("^/api/v2/certificates/([A-Za-z0-9_-]+)/revoke$");
    private static final Pattern DOC_ID_TOKEN =
            Pattern.compile("docId=([A-Za-z0-9_-]+)");
    private static final Pattern CERT_ID_TOKEN =
            Pattern.compile("certId=([A-Za-z0-9_-]+)");

    private AuditBusinessFormatter() {}

    public static Map<String, Object> toBusinessView(AuditTrailResponseDTO trail, GatewayConfig cfg) {
        List<Map<String, Object>> businessEvents = new ArrayList<>();
        SagaTraceDTO trace = trail.getSagaTrace();

        for (AuditEventDTO evt : trail.getEvents()) {
            String action = evt.getAction() == null ? "" : evt.getAction();
            String detail = evt.getDetail() == null ? "" : evt.getDetail();

            String reason = null;
            String kvPart = detail;
            int reasonIdx = detail.indexOf("reason=");
            if (reasonIdx >= 0) {
                String r = detail.substring(reasonIdx + 7).trim();
                reason = r.isEmpty() ? null : r;
                kvPart = detail.substring(0, reasonIdx).trim();
            }

            Map<String, String> kv = parseKeyValues(kvPart);
            String docId = kv.get("docId");
            String receiptNo = kv.get("certId");
            if (receiptNo == null) {
                receiptNo = extractCertIdFromPath(evt.getPath());
            }
            String errorCode = kv.get("errorCode");
            String actorName = cfg.resolveDisplayName(evt.getClientId());
            String actorRole = roleLabel(evt.getRole());

            if ("NOTARIZE_COMMITTED".equals(action) && trace != null && !trace.getStepLogs().isEmpty()) {
                businessEvents.addAll(expandCommittedMilestones(
                        evt.getTimestampIso(), actorName, actorRole, docId, receiptNo, trace));
                continue;
            }

            switch (action) {
                case "NOTARIZE_COMMITTED" -> businessEvents.add(eventRow(
                        evt.getTimestampIso(), actorName, actorRole,
                        "Nộp hồ sơ và cấp chứng thực", docId, receiptNo,
                        "Thành công", null));
                case "NOTARIZE_COMPENSATED" -> businessEvents.add(eventRow(
                        evt.getTimestampIso(), actorName, actorRole,
                        "Hủy hồ sơ dở dang do bộ phận ký tạm gián đoạn", docId, receiptNo,
                        "Đã hủy an toàn", friendlyErrorReason(errorCode)));
                case "NOTARIZE_CONFLICT" -> businessEvents.add(eventRow(
                        evt.getTimestampIso(), actorName, actorRole,
                        "Kiểm tra tính trùng lặp nội dung hồ sơ", docId, receiptNo,
                        "Bị trùng lặp", "Nội dung hồ sơ đã tồn tại trong hệ thống"));
                case "VERIFY_VALID" -> businessEvents.add(eventRow(
                        evt.getTimestampIso(), actorName, actorRole,
                        "Đối chiếu tính toàn vẹn và hiệu lực hồ sơ", docId, receiptNo,
                        "Hợp lệ", null));
                case "VERIFY_REVOKED" -> businessEvents.add(eventRow(
                        evt.getTimestampIso(), actorName, actorRole,
                        "Đối chiếu tính toàn vẹn và hiệu lực hồ sơ", docId, receiptNo,
                        "Đã thu hồi", "Chứng thực của tài liệu đã bị thu hồi hiệu lực"));
                case "VERIFY_NOT_FOUND" -> businessEvents.add(eventRow(
                        evt.getTimestampIso(), actorName, actorRole,
                        "Đối chiếu tính toàn vẹn và hiệu lực hồ sơ", docId, receiptNo,
                        "Không tìm thấy", null));
                case "VERIFY_INVALID_SIGNATURE" -> businessEvents.add(eventRow(
                        evt.getTimestampIso(), actorName, actorRole,
                        "Đối chiếu tính toàn vẹn và hiệu lực hồ sơ", docId, receiptNo,
                        "Không hợp lệ", "Chữ ký số của tài liệu không khớp"));
                case "VERIFY_PENDING_REVIEW" -> businessEvents.add(eventRow(
                        evt.getTimestampIso(), actorName, actorRole,
                        "Đối chiếu tính toàn vẹn và hiệu lực hồ sơ", docId, receiptNo,
                        "Chờ duyệt", "Hồ sơ đang chờ công chứng viên phê duyệt"));
                case "VERIFY_REJECTED" -> businessEvents.add(eventRow(
                        evt.getTimestampIso(), actorName, actorRole,
                        "Đối chiếu tính toàn vẹn và hiệu lực hồ sơ", docId, receiptNo,
                        "Đã từ chối", "Hồ sơ đã bị công chứng viên từ chối"));
                case "CERT_APPROVED" -> businessEvents.add(eventRow(
                        evt.getTimestampIso(), actorName, actorRole,
                        "Phê duyệt và ký số phát hành chứng thực", docId, receiptNo,
                        "Thành công", null));
                case "CERT_REJECTED" -> businessEvents.add(eventRow(
                        evt.getTimestampIso(), actorName, actorRole,
                        "Từ chối hồ sơ công chứng", docId, receiptNo,
                        "Đã từ chối", reason));
                case "SHARE_CODE_CREATED" -> businessEvents.add(eventRow(
                        evt.getTimestampIso(), actorName, actorRole,
                        "Tạo mã chia sẻ hồ sơ cho bên xác minh", docId, receiptNo,
                        "Thành công", null));
                case "BATCH_VERIFY" -> businessEvents.add(eventRow(
                        evt.getTimestampIso(), actorName, actorRole,
                        "Đối chiếu hàng loạt hồ sơ", docId, receiptNo,
                        "Thành công", null));
                case "CERT_REVOKED" -> businessEvents.add(eventRow(
                        evt.getTimestampIso(), actorName, actorRole,
                        "Thu hồi hiệu lực chứng thực", docId, receiptNo,
                        "Thành công", reason));
                case "REVOKE_IDEMPOTENT" -> businessEvents.add(eventRow(
                        evt.getTimestampIso(), actorName, actorRole,
                        "Thu hồi hiệu lực chứng thực", docId, receiptNo,
                        "Thành công", "Hồ sơ đã được thu hồi trước đó"));
                case "DOCUMENT_DOWNLOADED" -> businessEvents.add(eventRow(
                        evt.getTimestampIso(), actorName, actorRole,
                        "Tải bản lưu từ kho hồ sơ", docId, receiptNo,
                        "Thành công", null));
                case "AUTH_DENIED_403" -> businessEvents.add(eventRow(
                        evt.getTimestampIso(), actorName, actorRole,
                        "Từ chối truy cập do không đủ thẩm quyền", docId, receiptNo,
                        "Từ chối", "Tài khoản không có quyền thực hiện thao tác này"));
                default -> businessEvents.add(eventRow(
                        evt.getTimestampIso(), actorName, actorRole,
                        "Hoạt động nghiệp vụ hệ thống", docId, receiptNo,
                        evt.getHttpStatus() >= 400 ? "Thất bại" : "Thành công", null));
            }
        }

        if (businessEvents.isEmpty() && trace != null && !trace.getStepLogs().isEmpty()) {
            businessEvents.addAll(expandCommittedMilestones(
                    null, "Hệ thống xử lý hồ sơ", "Tự động", null, null, trace));
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("trackingCode", trail.getCorrelationId());
        out.put("events", businessEvents);
        return out;
    }

    private static List<Map<String, Object>> expandCommittedMilestones(
            String timeIso, String requesterName, String requesterRole,
            String docId, String receiptNo, SagaTraceDTO trace) {
        String resolvedDocId = docId;
        String resolvedReceiptNo = receiptNo;

        for (String step : trace.getStepLogs()) {
            if (resolvedDocId == null) {
                Matcher m = DOC_ID_TOKEN.matcher(step);
                if (m.find()) resolvedDocId = m.group(1);
            }
            if (resolvedReceiptNo == null) {
                Matcher m = CERT_ID_TOKEN.matcher(step);
                if (m.find()) resolvedReceiptNo = m.group(1);
            }
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        for (String step : trace.getStepLogs()) {
            if (step.startsWith("STEP_1_FINGERPRINT_RESERVED")) {
                rows.add(eventRow(timeIso, "Hệ thống tiếp nhận", "Tự động",
                        "Kiểm tra tính trùng lặp nội dung hồ sơ",
                        resolvedDocId, resolvedReceiptNo, "Thành công", null));
            } else if (step.startsWith("STEP_2_STORAGE_SAVED")) {
                rows.add(eventRow(timeIso, requesterName, requesterRole,
                        "Lưu bản gốc vào kho lưu trữ an toàn",
                        resolvedDocId, resolvedReceiptNo, "Thành công", null));
            } else if (step.startsWith("STEP_3_NOTARY_SIGNED")) {
                rows.add(eventRow(timeIso, "Hệ thống cấp chứng thực", "Tự động",
                        "Cấp chứng thực và ký số tài liệu",
                        resolvedDocId, resolvedReceiptNo, "Thành công", null));
            }
        }
        if (rows.isEmpty()) {
            rows.add(eventRow(timeIso, requesterName, requesterRole,
                    "Nộp hồ sơ và cấp chứng thực",
                    resolvedDocId, resolvedReceiptNo, "Thành công", null));
        }
        return rows;
    }

    private static Map<String, Object> eventRow(String time, String actorName, String actorRole,
                                                String action, String docId, String receiptNo,
                                                String result, String reason) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("time", time);
        row.put("actorName", actorName);
        row.put("actorRole", actorRole);
        row.put("action", action);
        row.put("docId", docId);
        row.put("receiptNo", receiptNo);
        row.put("result", result);
        row.put("reason", reason);
        return row;
    }

    private static String friendlyErrorReason(String errorCode) {
        if (errorCode == null || errorCode.isBlank()) {
            return "Quá trình xử lý hồ sơ bị gián đoạn tạm thời";
        }
        return switch (errorCode) {
            case "NOTARY_SIGNING_FAILED" -> "Bộ phận ký số tạm thời gián đoạn";
            case "SERVICE_UNAVAILABLE" -> "Dịch vụ xử lý hồ sơ hiện tạm ngưng";
            case "STORAGE_NODE_OFFLINE" -> "Kho lưu trữ tạm thời không sẵn sàng";
            case "PAYLOAD_TOO_LARGE" -> "Dung lượng tệp vượt quá giới hạn cho phép";
            case "DUPLICATE_HASH" -> "Nội dung hồ sơ đã tồn tại trong hệ thống";
            default -> "Quá trình xử lý hồ sơ bị gián đoạn tạm thời";
        };
    }

    private static String roleLabel(ClientRole role) {
        if (role == null) return "Không xác định";
        return switch (role) {
            case REQUESTER -> "Người nộp hồ sơ";
            case VERIFIER -> "Bên xác minh";
            case NOTARY_OFFICER -> "Công chứng viên";
            case AUDITOR -> "Kiểm toán viên";
            case ADMIN -> "Quản trị hệ thống";
        };
    }

    private static Map<String, String> parseKeyValues(String kvPart) {
        Map<String, String> map = new LinkedHashMap<>();
        if (kvPart == null || kvPart.isBlank()) return map;
        String[] tokens = kvPart.trim().split("\\s+");
        for (String t : tokens) {
            int eq = t.indexOf('=');
            if (eq > 0 && eq < t.length() - 1) {
                map.put(t.substring(0, eq), t.substring(eq + 1));
            }
        }
        return map;
    }

    private static String extractCertIdFromPath(String path) {
        if (path == null) return null;
        Matcher m = CERT_PATH_PATTERN.matcher(path);
        return m.matches() ? m.group(1) : null;
    }
}