# SOA Notary System — API Specification v2.1

**Base URL (Tailscale testbed):** `http://100.106.146.24:8080`
**API Prefix:** `/api/v2`
**Transport:** HTTP/1.1 (JSON UTF-8, `multipart/form-data`, binary streaming, SSE `text/event-stream`)
**Legacy v1 Routes (`/api/*`):** Mặc định **tắt** (`security.legacyV1.enabled=false`) để không vượt rào RBAC.

---

## 1. Kiến trúc & Quy ước giao thức

### 1.1 Ánh xạ SOA, luồng dữ liệu lớn & giả định đa node
- **Composite Application (4 client `.jar` mỏng dùng chung `soa-client-core`):** `requester.jar`, `verifier.jar`, `auditor.jar`, `server-console.jar`.
- **Orchestration & Policy:** `soa-gateway` (Javalin 6.3.0) — giữ mỏng: xác thực `X-Api-Key`/RBAC, kiểm tra dung lượng, tính SHA-256 dạng stream, điều phối Saga, định tuyến download theo `storageNodeId`, ghi audit `logs/audit.jsonl`, phát SSE.
- **Service Directory:** `soa-broker` (Java RMI Registry + Heartbeat 3s + Round-Robin + Callback Topology).
- **Control Plane vs Data Plane:**
  - `service-fingerprint`: chỉ nhận `sha256Hex` + metadata qua RMI (không nhận `byte[]` tệp).
  - `service-storage`: nhận/trả tệp theo mảnh `512 KB` qua RMI bọc `GzipSocket` hiện có (RAM ổn định, không cần mở thêm cổng firewall).
  - `service-notary`: ký số RSA-2048 (`SHA256withRSA`), sổ cái SQLite (`notary_ledger`), thu hồi chứng thư (`REVOKED`), phát hành `SignedCrlSnapshot`, hỗ trợ bù trừ (`CompensatableRemote`).
- **Giả định triển khai đa node:**
  - `service-storage` mở rộng nhiều node thoải mái vì thao tác tải về (`download`) định tuyến thẳng theo `storageNodeId` lưu trong sổ cái (qua `ServiceBrokerRemote.lookupServiceById`).
  - `service-fingerprint` (`index.db`) và `service-notary` (`ledger.db`) mỗi dịch vụ nên chạy **1 node chính** khi dùng SQLite cục bộ riêng, tránh lệch chỉ mục/sổ cái giữa các node.

  ### 1.1b Sơ đồ ánh xạ 3 tầng SOA + Broker (Publish / Find / Interact)

```text
+-------------------------------------------------------------------------+
| TẦNG 1 — COMPOSITE APPLICATION (4 thin client JAR + soa-client-core)    |
|  [requester.jar]   [verifier.jar]   [auditor.jar]   [server-console.jar]|
|    (hoangdesamac)      (Phuc20)     (Trần Thanh Quý)   (Đinh Quang Đại) |
+------------------------------------+------------------------------------+
                                     | HTTP/1.1 + X-Api-Key + X-Correlation-ID
                                     | (multipart 50 MiB / JSON / binary / SSE)
                                     v
+-------------------------------------------------------------------------+
| TẦNG 2 — ORCHESTRATION, POLICY & API GATEWAY (soa-gateway / Javalin)    |
|  RBAC + SHA-256 stream + Saga Orchestrator + Audit JSONL + SSE Broadcaster
+------------------+----------------------------------+-------------------+
                   | (2) FIND                         | (3) INTERACT
                   | lookupService / lookupServiceById| RMI / GzipSocket
                   | + Topology Callback (push)       | (chunk 512 KB)
                   v                                  v
+----------------------------------+  +-----------------------------------+
| SERVICE BROKER (soa-broker)      |  | TẦNG 3 — ATOMIC SERVICES (RMI)    |
|  RMI Registry :1099              |  |                                   |
|  Heartbeat 3s | Round-Robin      |<-+-[service-fingerprint] (index.db)  |
|  Registry Map | Node Status      |<-+-[service-storage-N] (vault + db)  |
|  (1) PUBLISH: registerService()  |<-+-[service-notary] (ledger.db+RSA)  |
+----------------------------------+  +-----------------------------------+

```

### 1.2 Headers chuẩn

| Header | Chiều | Bắt buộc | Mô tả |
| :--- | :--- | :--- | :--- |
| `X-Api-Key` | Request | Có (trừ route `Public`) | Khóa định danh client. Server chỉ lưu bản băm SHA-256 của key để ánh xạ `(clientId, role)`. **Không** truyền qua query string SSE. |
| `X-Client-ID` | Request | Khuyến nghị | Đối chiếu với `clientId` gắn với `X-Api-Key`. Lệch trả `403 CLIENT_ID_MISMATCH`. |
| `X-Correlation-ID` | Req / Resp | Tùy chọn | Mã truy vết đầu-cuối (`CID-XXXXXXXX`). Server tự sinh nếu thiếu và trả lại trong header + JSON + log audit. |
| `X-Transaction-ID` | Response | **Đã gỡ ở v2.1** | Không còn trả trên endpoint nghiệp vụ. Mã `txId` nội bộ chỉ còn trong `GET /api/v2/admin/traces/{correlationId}` (`ADMIN`). |
| `X-Client-Version` | Request | Tùy chọn | Phiên bản client (ví dụ `2.1.0`). Server trả kèm `X-Server-API-Version: 2.1`. |

### 1.3 Vai trò & Ma trận RBAC

| Vai trò (`ClientRole`) | Thành viên phụ trách | Module UI | Tóm tắt quyền (v2.1 — SoD & Least Privilege) |
| :--- | :--- | :--- | :--- |
| `REQUESTER` | `hoangdesamac` | `client-requester` | Nộp tài liệu, xem danh sách/chi tiết/biên lai & tải tệp **của chính mình**, đọc CRL snapshot. |
| `VERIFIER` | `Phuc20` | `client-verifier` | Đọc CRL snapshot, xác minh online/batch, tải biên lai & tệp gốc để đối chiếu. |
| `NOTARY_OFFICER` | `notary-1` (`notary-1-v2-key`) | *(Mới ở v2.1)* | Thực hiện thu hồi chứng thư (`POST /api/v2/certificates/{receiptId}/revoke`). Tách khỏi `AUDITOR` để bảo đảm nguyên tắc SoD. |
| `AUDITOR` | `Trần Thanh Quý` | `client-auditor` | **Chỉ đọc/kiểm toán:** tra cứu `ledger`, xem `audit/{correlationId}` (bản nghiệp vụ tiếng Việt sạch), xem/tải biên lai & tệp. Gọi `/revoke` trả `403`. |
| `ADMIN` | `Đinh Quang Đại` | `client-server-console` | **Chỉ vận hành & kỹ thuật:** `admin/cluster`, SSE `admin/events`, **`admin/traces/{correlationId}`** (raw `AuditEventDTO` + `SagaTraceDTO`). Bị chặn `403` khi gọi `download`, `ledger`, `documents/{docId}`, `audit/{correlationId}`. Hook chaos mặc định trả `404`. |

> **Quy tắc mã lỗi xác thực:** Thiếu hoặc sai `X-Api-Key` trên route cần xác thực -> `401 UNAUTHORIZED`. Key hợp lệ nhưng sai vai trò / lệch `X-Client-ID` / không phải chủ sở hữu tài liệu (với `REQUESTER`) -> `403 FORBIDDEN`. Riêng route `Public`, nếu thiếu hoặc gửi sai `X-Api-Key` / `Authorization`, server vẫn trả `200 OK` bản rút gọn thay vì `401`.

### 1.4 Cấu trúc lỗi JSON thống nhất

```json
{
  "errorCode": "FORBIDDEN_ROLE",
  "message": "Vai tro REQUESTER khong duoc phep goi endpoint nay",
  "correlationId": "CID-A1B2C3D4",
  "timestampIso": "2026-12-22T10:05:12.345Z",
  "path": "/api/v2/certificates/CERT-12345678/revoke"
}
```

Mã trạng thái HTTP chuẩn: `200`, `201`, `400`, `401`, `403`, `404`, `409`, `413`, `502`, `503`.

### 1.5 Định dạng chữ ký RSA-2048 (`SHA256withRSA`, Base64)
- **Biên lai công chứng (giữ nguyên tương thích v1):**
  `{docId}|{sha256Hex}|{author}|{timestampIso}`
  *(Ràng buộc v2: `author` không được chứa ký tự `|`, độ dài tối đa 120 ký tự; `timestampIso` dùng chuẩn UTC `Instant.toString()`.)*
- **CRL Snapshot (`SignedCrlSnapshot`, tách miền):**
  `CRL-V2|{version}|{issuedAtIso}|{keyId}|{entry1;entry2;...}`
  trong đó mỗi phần tử sắp xếp tăng dần theo `certificateId` có dạng `{certificateId},{docId},{sha256Hex},{revokedAtIso}` (dùng dấu phẩy `,` để tách trường vì timestamp ISO-8601 đã chứa dấu `:`; nếu danh sách rỗng thì phần tử cuối là chuỗi rỗng `""`).
- **Chuẩn thời gian & băm:** `issuedAtIso` và `revokedAtIso` dùng chuẩn UTC `Instant.toString()`; `sha256Hex` lưu và ký ở dạng 64 ký tự hex chữ thường (lowercase).
- **`keyId`:** 16 ký tự hex đầu (uppercase) của `SHA-256(publicKeyX509DerBytes)`.

---

## 2. Danh sách Endpoints `/api/v2`

### 2.1 Nhóm Chung

#### `GET /api/v2/health` — *Public*
- Trả `200 OK`:
```json
{
  "status": "UP",
  "apiVersion": "2.1",
  "timestampIso": "2026-12-22T10:00:00Z"
}
```
- Nếu request kèm `X-Api-Key` hợp lệ của `ADMIN`, bổ sung `gatewayId`, `broker`, `registeredNodesCount`, `crlVersion`.
- Nếu `X-Api-Key` hoặc `Authorization` sai/không hợp lệ trên route `Public` (bao gồm cả `GET /api/v2/health` và `GET /api/v2/crypto/public-key`), server **vẫn trả `200 OK` bản rút gọn** thay vì `401`.

#### `GET /api/v2/crypto/public-key` — *Public*
- Trả `200 OK`:
```json
{
  "algorithm": "RSA-2048",
  "signatureAlgorithm": "SHA256withRSA",
  "keyId": "A1B2C3D4E5F60718",
  "publicKeyBase64": "<X.509 Base64 DER>",
  "publicKeyPem": "-----BEGIN PUBLIC KEY-----\n...\n-----END PUBLIC KEY-----",
  "canonicalReceiptFormat": "docId|sha256Hex|author|timestampIso",
  "canonicalCrlFormat": "CRL-V2|version|issuedAtIso|keyId|entries"
}
```

#### `GET /api/v2/revocations/snapshot` — *`REQUESTER | VERIFIER | AUDITOR | ADMIN`*
- Trả `200 OK` (được Gateway cache ngắn hạn và vô hiệu ngay khi có lệnh thu hồi mới):
```json
{
  "version": 3,
  "issuedAtIso": "2026-12-22T10:05:00Z",
  "keyId": "A1B2C3D4E5F60718",
  "entries": [
    {
      "certificateId": "CERT-8F12A3BC",
      "docId": "DOC-44C910AA",
      "sha256Hex": "<64-hex>",
      "revokedAtIso": "2026-12-22T10:04:12Z"
    }
  ],
  "signatureBase64": "<Base64 SHA256withRSA>"
}
```
- **Quy tắc hiển thị offline phía Verifier:** kiểm tra chữ ký `SignedCrlSnapshot` bằng `publicKeyBase64`; nếu hợp lệ hiển thị `VALID (theo CRL v{version} lúc {issuedAtIso})` hoặc `REVOKED`; nếu không có CRL cục bộ thì hiển thị cảnh báo `CHƯA KIỂM CHỨNG THU HỒI TRỰC TUYẾN`.

---

### 2.2 Nhóm Requester

#### `POST /api/v2/documents/notarize` — *`REQUESTER`*
- Content-Type: `multipart/form-data`
  - `file` *(bắt buộc)*: tệp nhị phân, rỗng trả `400 EMPTY_FILE`, vượt trần nghiệp vụ (mặc định `52428800` bytes = 50 MiB) trả `413 PAYLOAD_TOO_LARGE`.
  - `author` *(tùy chọn)*: mặc định là `clientId`; cấm ký tự `|`, tối đa 120 ký tự (`400 INVALID_AUTHOR`).
  - *Bỏ qua hoàn toàn* bất kỳ trường `simulateFailure` nào do client gửi.
- **Cấu hình giới hạn multipart ở Jetty (Javalin 6.3.0):** đặt trần Jetty cao hơn nhẹ so với 50 MiB (ví dụ `52 MB` cho file / `55 MB` cho request) để Gateway tự cắt đúng mốc `52428800` bytes ngay trong lúc stream và trả JSON `413 PAYLOAD_TOO_LARGE`; đồng thời bắt/ánh xạ mọi exception vượt trần của Jetty sang `413 PAYLOAD_TOO_LARGE` thay vì để lọt `500`.
- Luồng xử lý: stream `InputStream` -> `DigestInputStream` (SHA-256) + tệp tạm theo `docId` -> `service-fingerprint.reserveHashDigest(...)` (chỉ hash + metadata) -> `service-storage` ghi chunk `512 KB` qua `GzipSocket` -> `service-notary.signAndRecordV2(...)` -> `service-fingerprint.commitHash(...)` -> xóa tệp tạm trong `finally`.
- Phản hồi:
  - `201 Created` *(v2.1: response phẳng nghiệp vụ — đã lược `txId`, `sagaTrace`, `storageNodeId`, `storage`, `certificateId`)*:
    ```json
    {
      "docId": "DOC-40323773",
      "receiptId": "CERT-0927FA37",
      "notarialNo": "CERT-0927FA37",
      "signerKeyId": "C8C0C32594E2E853",
      "fileName": "bao-cao.pdf",
      "author": "hoangdesamac",
      "ownerClientId": "hoangdesamac",
      "fileSizeBytes": 31457280,
      "sha256": "<64-hex>",
      "rsaSignatureBase64": "<Base64>",
      "summaryStatus": "ISSUED",
      "statusLabel": "Đã tiếp nhận và cấp chứng thực",
      "submittedAt": "2026-12-23T02:25:33.637498284Z"
    }
    ```
  - `409 Conflict`: `DUPLICATE_HASH` (tài liệu đã tồn tại trong chỉ mục).
  - `413 Payload Too Large`: `PAYLOAD_TOO_LARGE` (tệp vượt `52428800` bytes hoặc vượt trần request của Jetty).
  - `503 Service Unavailable`: `SERVICE_UNAVAILABLE` hoặc `NOTARY_SIGNING_FAILED` (kèm `sagaTrace` chứng minh đã rollback `storage` và `fingerprint`).

#### `GET /api/v2/documents` — *`REQUESTER`*
- Query params: `status` (`ACTIVE` | `REVOKED`), `page` (mặc định `0`), `size` (mặc định `20`, tối đa `100`).
- Chỉ trả các bản ghi có `ownerClientId == caller.clientId` dưới dạng `PageResponse<LedgerEntryDTO>`.

#### `GET /api/v2/documents/{docId}` — *`REQUESTER` (chỉ chủ sở hữu) | `AUDITOR`* *(v2.1: `ADMIN` nhận `403`)*
- Trả `200 OK` (`LedgerEntryDTO`), `403 FORBIDDEN_OWNER` nếu Requester truy cập tệp người khác, `404 NOT_FOUND` nếu không tồn tại.

#### `HEAD /api/v2/documents/{docId}/download` & `GET /api/v2/documents/{docId}/download` — *`REQUESTER` (chỉ chủ sở hữu) | `VERIFIER` | `AUDITOR`* *(v2.1: `ADMIN` nhận `403`)*
- Gateway tra cứu `storageNodeId` từ sổ cái rồi định tuyến thẳng tới đúng node lưu trữ (qua `ServiceBrokerRemote.lookupServiceById`), đọc stream theo mảnh `512 KB`.
- Response headers:
  - `Content-Type: application/octet-stream`
  - `Content-Length: <fileSizeBytes>`
  - `ETag: "<sha256Hex>"`
  - `X-File-SHA256: <sha256Hex>`
  - `X-Document-ID: <docId>`
  - `X-Certificate-Status: ACTIVE | REVOKED`
  - `Content-Disposition: attachment; filename="<ascii-safe>"; filename*=UTF-8''<url-encoded>`
- Lỗi: `403`, `404`, hoặc `503 STORAGE_NODE_OFFLINE` (khi node giữ tệp đang ngắt kết nối).

#### `GET /api/v2/receipts/{certificateId}` — *`REQUESTER` (chỉ chủ sở hữu) | `VERIFIER` | `AUDITOR` | `ADMIN`*
- Trả `200 OK` (`LedgerEntryDTO` gồm cả `receipt`, `status`, `revokedAtIso`, `revokedBy`, `revocationReason`, `fileSizeBytes`).

---

### 2.3 Nhóm Verifier

#### `POST /api/v2/verify` — *`VERIFIER`*
- Chấp nhận **1 trong 2 định dạng**:
  - `multipart/form-data`: trường `file` (stream tính SHA-256, trần `52428800` bytes; áp cùng cấu hình Jetty `52 MB` file / `55 MB` request và map ngoại lệ vượt trần về `413 PAYLOAD_TOO_LARGE`).
  - `application/json`: `{ "sha256Hex": "<64-hex>" }` — `sha256Hex` được kiểm tra theo regex `^[0-9a-fA-F]{64}$` rồi chuẩn hóa về lowercase trước khi tra cứu (sai định dạng trả `400 INVALID_HASH`).
- Trả `200 OK`:
```json
{
  "authentic": true,
  "verificationStatus": "VALID",
  "correlationId": "CID-VRF12345",
  "sha256Hex": "<64-hex>",
  "indexStatus": "COMMITTED",
  "signatureValid": true,
  "revoked": false,
  "crlVersion": 3,
  "docId": "DOC-44C910AA",
  "receipt": { "...": "..." },
  "revocation": null
}
```
- Các giá trị `verificationStatus`: `VALID` (`authentic=true`), `REVOKED` (`authentic=false`), `NOT_FOUND` (`authentic=false`), `INVALID_SIGNATURE` (`authentic=false`).

#### `POST /api/v2/verify/batch` — *`VERIFIER`*
- Body `application/json` (tối đa `100` mục -> `400 BATCH_LIMIT_EXCEEDED`):
```json
{
  "items": [
    { "clientRef": "hop-dong-1.pdf", "sha256Hex": "<64-hex>" },
    { "clientRef": "bao-cao-2.docx", "sha256Hex": "<64-hex>" }
  ]
}
```
- **Kiểm tra hash:** `sha256Hex` của từng mục được kiểm tra theo regex `^[0-9a-fA-F]{64}$` và chuẩn hóa về lowercase (sai định dạng trả `400 INVALID_HASH`).
- Trả `200 OK`: `{ "correlationId", "crlVersion", "summary": { "total", "valid", "revoked", "notFound", "invalidSignature" }, "results": [ { "clientRef", "sha256Hex", "authentic", "verificationStatus", "docId", "certificateId", "revokedAtIso" } ] }`.

---

### 2.4 Nhóm Auditor

#### `GET /api/v2/ledger` — *`AUDITOR`* *(v2.1: `ADMIN` nhận `403`)*
- Query params: `status` (`ACTIVE` | `REVOKED`), `ownerClientId`, `sha256` (nếu truyền thì kiểm tra regex `^[0-9a-fA-F]{64}$` và chuẩn hóa lowercase, sai trả `400 INVALID_HASH`), `from` (ISO-8601), `to` (ISO-8601), `page` (mặc định `0`), `size` (mặc định `20`, tối đa `100`).
- Trả `200 OK` (`PageResponse<LedgerEntryDTO>`):
```json
{
  "items": [
    {
      "certificateId": "CERT-8F12A3BC",
      "txId": "TX-12345678",
      "correlationId": "CID-A1B2C3D4",
      "docId": "DOC-44C910AA",
      "fileName": "bao-cao.pdf",
      "fileSizeBytes": 31457280,
      "author": "hoangdesamac",
      "ownerClientId": "hoangdesamac",
      "sha256Hex": "<64-hex>",
      "rsaSignatureBase64": "<Base64>",
      "timestampIso": "2026-12-22T10:01:00Z",
      "storageNodeId": "storage-node-1",
      "status": "ACTIVE",
      "revokedAtIso": null,
      "revokedBy": null,
      "revocationReason": null
    }
  ],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1
}
```

#### `GET /api/v2/audit/{correlationId}` — *`AUDITOR`* *(v2.1: `ADMIN` nhận `403`)*
- Trả **bản nghiệp vụ tiếng Việt sạch** (đọc từ vòng đệm + `logs/audit.jsonl` của Gateway, tương thích ngược cả log v2.0). Dữ liệu kỹ thuật thô (`AuditEventDTO`, `sagaTrace`, `txId`, `STEP_*`) đã tách sang `GET /api/v2/admin/traces/{correlationId}`.
- Trả `200 OK`:
```json
{
  "trackingCode": "CID-3AA9A692",
  "events": [
    {
      "time": "2026-12-23T02:25:33.260336700Z",
      "actorName": "Hệ thống tiếp nhận",
      "actorRole": "Tự động",
      "action": "Kiểm tra tính trùng lặp nội dung hồ sơ",
      "docId": "DOC-40323773",
      "receiptNo": "CERT-0927FA37",
      "result": "Thành công",
      "reason": null
    }
  ]
}
```
- Trả `404 NOT_FOUND` nếu không có sự kiện nào ứng với `correlationId`.

#### `POST /api/v2/certificates/{receiptId}/revoke` — *`NOTARY_OFFICER`* *(v2.1 SoD: `AUDITOR` nhận `403`)*
- Body `application/json`: `{ "reason": "Phat hien sai lech thong tin phap ly" }` (bắt buộc, `5–500` ký tự -> `400`).
- **Idempotent:**
  - Lần đầu thu hồi: chuyển `status = REVOKED`, lưu `revokedAtIso` (UTC `Instant.toString()`), `revokedBy = caller.clientId`, `revocationReason`, tăng nguyên tử `crlVersion`, vô hiệu cache CRL của Gateway, đẩy sự kiện SSE `revocation`, trả `200 OK` (`alreadyRevoked: false`).
  - Gọi lại trên chứng thư đã `REVOKED`: giữ nguyên dấu thời gian và `crlVersion`, trả `200 OK` (`alreadyRevoked: true`).
  - Không tìm thấy `receiptId`: trả `404 NOT_FOUND`.
- Mẫu `200 OK`:
```json
{
  "docId": "DOC-40323773",
  "receiptId": "CERT-0927FA37",
  "notarialNo": "CERT-0927FA37",
  "signerKeyId": "C8C0C32594E2E853",
  "status": "REVOKED",
  "statusLabel": "Đã thu hồi hiệu lực",
  "revokedAtIso": "2026-12-23T02:25:34.072425657Z",
  "revokedBy": "notary-1",
  "revocationReason": "Kiem thu tach quyen SoD giai doan 1",
  "crlVersion": 1,
  "alreadyRevoked": false
}
```

---

### 2.5 Nhóm Admin (`server-console`)

#### `GET /api/v2/admin/cluster` — *`ADMIN`*
- Trả `200 OK`:
```json
{
  "gatewayId": "gateway-win-1",
  "nodes": [],
  "recentEvents": [],
  "metrics": {
    "totalNotarizeRequests": 12,
    "committedCount": 10,
    "compensatedCount": 1,
    "conflictCount": 1,
    "verifyRequests": 8,
    "revokedCount": 1,
    "auth401Count": 2,
    "auth403Count": 3,
    "payload413Count": 1,
    "avgLatencyMs": 412.5,
    "usedHeapMb": 68,
    "maxHeapMb": 512
  },
  "crlVersion": 3,
  "chaosEnabled": false,
  "chaosSagaFailArmed": false
}
```

#### `GET /api/v2/admin/events` — *`ADMIN`*
- Content-Type: `text/event-stream; charset=utf-8`, `Cache-Control: no-cache`, `Connection: keep-alive`.
- Xác thực bằng header `X-Api-Key`.
- Các loại `event:`: `snapshot` (gửi ngay khi kết nối), `topology`, `metrics`, `audit`, `revocation`. Gửi dòng chú thích `: ping\n\n` mỗi `10s` để giữ kết nối qua NAT/Tailscale.
- Fallback: nếu kết nối SSE gián đoạn, `soa-client-core` tự thử reconnect và tạm chuyển sang poll `GET /api/v2/admin/cluster` mỗi `3s`.

#### `GET /api/v2/admin/traces/{correlationId}` — *`ADMIN`* *(mới ở v2.1)*
- Trả raw `AuditTrailResponseDTO` (gồm danh sách `AuditEventDTO` gốc và `sagaTrace`: `txId`, `correlationId`, `finalState`, `stepLogs` `STEP_1..STEP_4`) để đội vận hành truy vết sự cố.
- Các vai trò khác (`AUDITOR`, `REQUESTER`) nhận `403`.

#### `POST /api/v2/admin/chaos/saga-fail` — *Chỉ dev (`ADMIN` + cờ chaos bật)*
- **Mặc định ở v2.1:** khi `chaos.enabled=false` trên Gateway, route không đăng ký và trả **`404 Not Found`**.
- Khi bật ở môi trường dev/test: nhận `{ "mode": "ONCE" | "OFF" }`. Chế độ `"ONCE"` ép lỗi `NOTARY_SIGNING_FAILED` (`503`) ở lần `notarize` kế tiếp, tự tắt cờ về `OFF` và rollback sạch `storage` + `fingerprint`.

---

## 3. Ánh xạ thay đổi lõi (chuẩn bị cho Giai đoạn 2)

- **Bổ sung `soa-contract`:** `ClientRole`, `ApiErrorDTO`, `PageResponse<T>`, `LedgerEntryDTO`, `RevocationRecordDTO`, `SignedCrlSnapshotDTO`, `PublicKeyInfoDTO`, `AuditEventDTO`, `VerifyResultDTO`, `BatchVerifyRequestDTO`, `BatchVerifyResponseDTO`, `StorageFileMetaDTO`, `ClusterSnapshotDTO`.
- **Nâng cấp interface RMI:**
  - `FingerprintRemote`: thêm `reserveHashDigest(...)`, `verifyHashDigest(String sha256Hex, String correlationId)`.
  - `StorageRemote`: thêm `beginUpload(...)`, `uploadChunk(...)`, `finishUpload(...)`, `getFileMeta(String docId)`, `readChunk(String docId, long offset, int maxLength)`.
  - `NotaryRemote`: `extends CompensatableRemote`; thêm `getPublicKeyInfo()`, `signAndRecordV2(...)`, `verifyByHashV2(...)`, `queryLedger(...)`, `findByCertificateId(...)`, `findByDocId(...)`, `revokeCertificate(...)`, `getCrlSnapshot()`, `countRevoked()`.
  - `ServiceBrokerRemote`: thêm `lookupServiceById(String serviceName, String nodeId)` để `download` luôn tới đúng `storageNodeId`.
- **Migration SQLite an toàn (`service-notary`):** kiểm tra `PRAGMA table_info(notary_ledger)` rồi `ALTER TABLE ADD COLUMN` cho `owner_client_id`, `correlation_id`, `file_size_bytes`, `status`, `revoked_at_iso`, `revoked_by`, `revocation_reason`; thêm bảng `crl_state(id INTEGER PRIMARY KEY CHECK(id=1), version INTEGER NOT NULL, updated_at TEXT NOT NULL)`.