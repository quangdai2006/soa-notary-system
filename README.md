# Hệ thống Đăng ký, Lưu trữ & Chứng thực Tài liệu Số Phân tán (SOA Notary System — API v2.1)

Hệ thống chứng thực tài liệu số phân tán theo kiến trúc **SOA (`Publish - Find - Interact`)**, kết hợp cổng **HTTP/1.1 (Javalin 6.3.0)** với cụm **Java RMI**, **Custom RMI Socket (GZIP + Timeout)**, **SSE (`text/event-stream`)** và **Saga Rollback**. Bản **v2.1 (`refactor/v2.1-phase2`)** tách biệt 5 vai trò theo **SoD (Separation of Duties)**, bổ sung **Share Token** cho bàn giao có ủy quyền, **HTTP Caching (`ETag` / `If-None-Match` -> `304`)**, kiểm tra toàn vẹn **SHA-256** theo luồng và **loại bỏ hoàn toàn UDP telemetry/heartbeat (port 9099)**.

> **Ghi chú đặc tả API:** Tài liệu chi tiết endpoint, header và mã lỗi nằm tại [`docs/API_SPEC.md`](./docs/API_SPEC.md).

---

## 1. Kiến trúc & Phân tách vai trò (API v2.1)

### Cụm dịch vụ lõi & Gateway
| Thành phần | Môi trường | Giao thức / Cổng | Vai trò chính |
| :--- | :--- | :--- | :--- |
| `soa-contract` | Thư viện lõi | RMI + DTO | Remote interfaces, DTO (`LedgerEntryDTO`, `ShareTokenDTO`, ...), `CustomRMISocketFactory` (GZIP). |
| `soa-broker` | WSL2 Ubuntu | RMI Registry (`1099`) | Đăng ký dịch vụ, Round-Robin, TCP/RMI heartbeat & topology callback. |
| `service-fingerprint` | WSL2 Ubuntu | RMI (`2001`) | Chỉ mục băm SHA-256 (`index.db`), chống trùng lặp, bù trừ khi rollback. |
| `service-notary` | WSL2 Ubuntu | RMI (`2003`) | Ký/xác minh RSA-2048 (`SHA256withRSA`), sổ cái `ledger.db` (WAL), CRL snapshot. |
| `service-storage` | Windows Host | RMI + GZIP (`2002+`) | Lưu/đọc tệp theo mảnh `512 KB` (`storage_vault/`), hỗ trợ mở rộng nhiều node. |
| `soa-gateway` | Windows Host | HTTP/1.1 (`8080`) + SSE | Xác thực `X-Api-Key`, RBAC/SoD, điều phối Saga, `ShareTokenStore`, `ETag/304`, audit JSONL. |

### 5 Client Desktop (tách quyền SoD)
| Module JAR | Vai trò (`ClientRole`) | Phụ trách / Ghi chú | Quyền & phạm vi chính |
| :--- | :--- | :--- | :--- |
| `client-requester` | `REQUESTER` | `hoangdesamac` | Nộp hồ sơ, xem danh sách sạch của mình, tạo `share-token`, tải tệp của chính mình. |
| `client-verifier` | `VERIFIER` | `Phuc20` | Xác minh hash/batch, kiểm tra CRL (`304`), tra cứu/tải qua `shareCode` (chặn `403` tải trực tiếp). |
| `client-notary-officer` | `NOTARY_OFFICER` | `notary-1` | Duyệt/từ chối/thu hồi chứng thư (`revoke`), tách riêng khỏi `AUDITOR` để tránh nhúng khóa chéo. |
| `client-auditor` | `AUDITOR` | Trần Thanh Quý | Chỉ đọc/kiểm toán: `GET /ledger`, `GET /audit/{correlationId}` (tiếng Việt nghiệp vụ), CRL. |
| `client-server-console` | `ADMIN` | Đinh Quang Đại | Giám sát cụm, SSE `/admin/events`, `GET /admin/traces/{cid}`; chặn `403` tải file nghiệp vụ. |

---

## 2. Điểm nổi bật ở v2.1 (so với v2.0)

* **Làm sạch payload & log:** `GET /documents` và `GET /ledger` không còn lộ `txId` / `storageNodeId`; endpoint chaos mặc định tắt (`404`).
* **Luồng bàn giao có kiểm soát:** `POST /api/v2/documents/{docId}/share-token` -> `GET /api/v2/verify/shared/{shareCode}/download` có ghi vết audit.
* **HTTP Caching & Integrity:** hỗ trợ `ETag` (cả strong và weak `W/`), `304 Not Modified` cho download & CRL snapshot, đối chiếu `SHA-256` trên luồng tải.
* **Đã loại bỏ hẳn UDP:** không dùng UDP telemetry/heartbeat (port 9099) để tránh lỗi khi khởi động chậm; giữ TCP/RMI heartbeat & callback hiện tại.
* **Thông báo LAN bổ sung:** có `LanMulticastNotifier` (cùng `ShareTokenStore` và `client-notary-officer` ở nhánh `refactor/v2.1-phase2`), ưu tiên kiểm chứng qua SSE + CRL khi chạy xuyên mạng.

---

## 3. Cài đặt môi trường & Firewall

1. Cài **WSL2 Ubuntu** (khuyến nghị `22.04+`) và **JDK 17 + Maven** trên cả Windows Host và WSL2.
2. Mở Inbound TCP trên Windows Defender Firewall (PowerShell Administrator):
   ```powershell
   New-NetFirewallRule -DisplayName "SOA-Notary-System-TCP" -Direction Inbound -Protocol TCP -LocalPort 1099,2001,2002,2003,2004,2012,8080 -Action Allow
   ```
3. Clone & build toàn bộ dự án trên nhánh `refactor/v2.1-phase2`:
   ```powershell
   git clone https://github.com/quangdai2006/soa-notary-system.git
   cd soa-notary-system
   git checkout refactor/v2.1-phase2
   mvn clean package -DskipTests
   ```

---

## 4. Khởi chạy cụm Hybrid (WSL2 + Windows)

* **IP mẫu (cập nhật theo card mạng thực tế sau mỗi lần reboot / WSL restart):**
  * `WSL_IP` (`eth0`): ví dụ `172.30.207.163`
  * `WIN_IP` (`vEthernet (WSL)`): ví dụ `172.30.192.1`
* **Cụm WSL2:** chuẩn hóa LF nếu cần rồi chạy `scripts/run-wsl-cluster.sh` (hoặc dùng đường dẫn `/mnt/c/...` tương ứng với repo) để bật `soa-broker` (`1099`), `service-fingerprint` (`2001`), `service-notary` (`2003`).
* **Cụm Windows:** bật `service-storage` (`2002`), `soa-gateway` (`8080`), chờ `/api/v2/health` trả `UP`, sau đó mở 5 client JAR kèm `SOA_SERVER_URL`, `SOA_API_KEY`, `SOA_CLIENT_ID`.
* **Lưu ý SSE:** khi gọi thủ công `GET /api/v2/admin/events`, luôn gửi `-H "Accept: text/event-stream"`.

---

## 5. Hạng mục đã kiểm thử (20/20 PASS trên `refactor/v2.1-phase2`)

* **Phase 1 — Auth, RBAC, Clean Payload & SSE:** `401` thiếu key, `404` chaos, `403` `ADMIN` tải trực tiếp, `AUDITOR` đọc audit tiếng Việt (`200`), `403` `AUDITOR` xem `/admin/traces/{cid}`, `GET /documents` & `GET /ledger` không lộ trường nội bộ, SSE `text/event-stream` với 3 node `ONLINE`.
* **Phase 2 — SoD, Share Token & Workflow:** `403` `VERIFIER` tải trực tiếp, `POST /share-token` tạo mã chia sẻ, `VERIFIER` tải qua `shareCode` (`200`), ánh xạ `workflowStatus` (`REVOKED` / `PENDING_REVIEW`).
* **Phase 3 — Caching & Integrity:** `200 -> 304` cho direct download, weak ETag `W/`, shared download và CRL snapshot; `SHA-256` stream khớp tuyệt đối.

---

## 6. Tồn đọng / Hướng phát triển tiếp theo

* Rebuild schema SQLite bỏ `UNIQUE` cứng trên `sha256_hex` + bảng `share_tokens` riêng (đa mã & thu hồi từng token).
* Dời ký RSA hẳn sang bước duyệt (`ISSUED`) & lưu `signer_key_id`.
* Gỡ cứng `chaosPanel` khỏi `ServerConsoleFrame.java` (nếu rà soát mã nguồn phục vụ chấm điểm).
* Tích hợp SMTP (`Mailpit`/`MailHog`) và chuẩn hóa luồng fallback Multicast/SSE.
* **Dữ liệu runtime:** `cache/` đã nằm trong `.gitignore`; SQLite/vault nằm tại `~/soa-notary-data` (WSL2) và `%USERPROFILE%\soa-notary-data` (Windows).

---

## 7. Dừng toàn bộ hệ thống

```powershell
wsl -e bash -lc "pkill -f 'soa-broker|service-fingerprint|service-notary' 2>/dev/null || true"
Stop-Process -Name java,javaw -Force -ErrorAction SilentlyContinue
```
