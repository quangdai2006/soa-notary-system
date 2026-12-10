# Hệ thống Đăng ký, Lưu trữ & Chứng thực Tài liệu Số Phân tán (SOA Notary System)

Hệ thống chứng thực tài liệu số phân tán được xây dựng theo **Kiến trúc hướng dịch vụ (SOA)** chuẩn mực (`Publish - Find - Interact`), kết hợp cổng giao tiếp **HTTP/1.1** bên ngoài với cụm dịch vụ **Java RMI** nội bộ, **Custom RMI Socket (nén GZIP + Timeout)** và cơ chế **hoàn tác bù trừ (Saga Rollback)** nhằm đảm bảo tính linh hoạt mở rộng và nhất quán dữ liệu đa trạm.

---

## 1. Kiến trúc hệ thống & Phân tách vai trò (7 Maven Modules)

| Module | Môi trường chạy | Giao thức & Cổng | Nhiệm vụ cốt lõi |
| :--- | :--- | :--- | :--- |
| **`soa-contract`** | Thư viện lõi | Java RMI + Custom Socket | Định nghĩa Remote Interfaces, Serializable DTO, `CustomRMISocketFactory` (nén GZIP + Timeout) và ngoại lệ `SagaStepException`. |
| **`soa-broker`** | WSL2 Ubuntu | RMI Registry (`TCP 1099`) | Sổ danh bạ dịch vụ động, giám sát nhịp tim (`Heartbeat 3s`), cân bằng tải Round-Robin và đẩy cảnh báo qua RMI Callback. |
| **`service-fingerprint`** | WSL2 Ubuntu | Java RMI (`TCP 2001`) | Tính mã băm SHA-256 chống trùng lặp, khóa bản ghi tạm `PENDING` trong `index.db` (SQLite) và xóa khi hoàn tác. |
| **`service-storage`** | Windows Host | Java RMI + GZIP (`TCP 2002`) | Nhận luồng tệp nén GZIP qua Custom Socket, lưu tệp xuống `storage_vault/` và xóa tệp vật lý khi hoàn tác. |
| **`service-notary`** | WSL2 Ubuntu | Java RMI (`TCP 2003`) | Ký số `SHA256withRSA` (RSA-2048), ghi sổ cái bất biến `ledger.db` (SQLite) và xác minh chữ ký. |
| **`soa-gateway`** | Windows Host | HTTP/1.1 (`8080`) + Callback | Cổng điều phối trung tâm (Javalin), gắn `X-Correlation-ID`, điều phối tuần tự 3 dịch vụ và kích hoạt Saga Rollback. |
| **`soa-client`** | Windows Desktop | HTTP/1.1 (`Swing + FlatLaf`) | Ứng dụng Desktop nộp tệp, giả lập lỗi, xác minh toàn vẹn và giám sát trạng thái cụm theo thời gian thực. |

---

## 2. Hướng dẫn cài đặt môi trường từ đầu (Dành cho máy mới tải dự án)

### 2.1. Cài đặt WSL2 Ubuntu trên Windows 11
1. Mở **PowerShell với quyền Administrator** và chạy lệnh:
   ```powershell
   wsl --install -d Ubuntu-22.04
   ```
2. Khởi động lại máy nếu được yêu cầu. Khi mở Ubuntu lần đầu, tạo `username` và `password` Linux.
3. Kiểm tra lại trên PowerShell để chắc chắn Ubuntu đang chạy ở chuẩn **WSL Version 2**:
   ```powershell
   wsl -l -v
   ```

### 2.2. Cài đặt OpenJDK 17 & Apache Maven trên cả 2 môi trường
* **Trên WSL2 Ubuntu (mở terminal Ubuntu):**
  ```bash
  sudo apt update && sudo apt install -y openjdk-17-jdk maven
  java -version
  mvn -version
  ```
* **Trên Windows 11 Host:** Cài đặt OpenJDK 17 LTS (Adoptium Temurin / Oracle JDK 17) và Apache Maven 3.8+, khai báo biến môi trường `JAVA_HOME`, `MAVEN_HOME` vào `Path`.

### 2.3. Mở tường lửa Windows Defender Firewall (Inbound Rules)
Để giao tiếp RMI và HTTP xuyên card mạng ảo giữa **Windows Host (`vEthernet (WSL)`)** và **WSL2 Ubuntu (`eth0`)** không bị chặn, bắt buộc mở Inbound TCP cho các cổng: **`1099, 2001, 2002, 2003, 2004, 2012, 8080`**.

* **Cách 1 — Mở nhanh bằng 1 lệnh PowerShell (Chạy với quyền Administrator):**
  ```powershell
  New-NetFirewallRule -DisplayName "SOA-Notary-System-TCP" -Direction Inbound -Protocol TCP -LocalPort 1099,2001,2002,2003,2004,2012,8080 -Action Allow
  ```
* **Cách 2 — Thêm thủ công qua giao diện Windows Defender Firewall:**
  1. Nhấn phím `Windows`, tìm và mở **Windows Defender Firewall with Advanced Security**.
  2. Chọn **Inbound Rules** (cột trái) -> bấm **New Rule...** (cột phải).
  3. Chọn **Port** -> **Next** -> chọn **TCP**, nhập danh sách cổng: `1099, 2001, 2002, 2003, 2004, 2012, 8080` -> **Next**.
  4. Chọn **Allow the connection** -> **Next** -> tích chọn cả 3 mục (**Domain**, **Private**, **Public**) -> **Next**.
  5. Đặt tên rule là `SOA-Notary-System-TCP` -> **Finish**.

---

## 3. Tải mã nguồn & Biên dịch dự án (Build)

```powershell
git clone https://github.com/quangdai2006/soa-notary-system.git
cd soa-notary-system
mvn clean package -DskipTests
```
*(Chờ Maven hiển thị `BUILD SUCCESS` cho cả 7 module).*

---

## 4. Hướng dẫn khởi chạy hệ thống đa trạm (Windows + WSL2)

### Cách A: Khởi chạy tự động bằng bộ Script 1-lệnh (Khuyên dùng)
Đứng tại thư mục gốc `soa-notary-system` trên Windows PowerShell:

1. **Khởi chạy cụm dịch vụ nền trên WSL2 (`soa-broker`, `service-fingerprint`, `service-notary`):**
   ```powershell
   wsl -e bash -c "chmod +x ./scripts/*.sh && ./scripts/run-wsl-cluster.sh"
   ```
2. **Khởi chạy cụm dịch vụ Windows (`service-storage`, `soa-gateway`) và giao diện `soa-client`:**
   ```powershell
   .\scripts\run-windows-cluster.ps1
   ```

### Cách B: Khởi chạy thủ công từng Terminal (Để quan sát log chi tiết từng node)

Trước tiên lấy địa chỉ IP thực tế của 2 trạm mạng:
* **Lấy `<IP_WSL>` (trên Terminal WSL2 Ubuntu):** `hostname -I | awk '{print $1}'` *(ví dụ: `172.30.207.163`)*
* **Lấy `<IP_WIN_WSL>` (trên Windows PowerShell):**
  ```powershell
  (Get-NetIPAddress -AddressFamily IPv4 | Where-Object { $_.InterfaceAlias -like "vEthernet (WSL*" }).IPAddress
  ```
  *(ví dụ: `172.30.192.1`)*

Mở **6 cửa sổ Terminal** và chạy lần lượt đúng thứ tự từ 1 đến 6:

1. **Terminal 1 (WSL2 Ubuntu) — Khởi động `soa-broker` (Port 1099):**
   ```bash
   java -jar soa-broker/target/soa-broker-1.0.0.jar <IP_WSL> 1099
   ```
2. **Terminal 2 (WSL2 Ubuntu) — Khởi động `service-fingerprint` (Port 2001):**
   ```bash
   java -jar service-fingerprint/target/service-fingerprint-1.0.0.jar <IP_WSL> 1099 <IP_WSL> 2001 fp-node-1
   ```
3. **Terminal 3 (WSL2 Ubuntu) — Khởi động `service-notary` (Port 2003):**
   ```bash
   java -jar service-notary/target/service-notary-1.0.0.jar <IP_WSL> 1099 <IP_WSL> 2003 notary-node-1
   ```
4. **Terminal 4 (Windows PowerShell) — Khởi động `service-storage` (Port 2002):**
   ```powershell
   java -jar service-storage\target\service-storage-1.0.0.jar <IP_WSL> 1099 <IP_WIN_WSL> 2002 storage-node-1
   ```
5. **Terminal 5 (Windows PowerShell) — Khởi động `soa-gateway` (Port 8080):**
   ```powershell
   java -jar soa-gateway\target\soa-gateway-1.0.0.jar <IP_WSL> 1099 <IP_WIN_WSL> 8080
   ```
6. **Terminal 6 (Windows PowerShell) — Mở ứng dụng Desktop `soa-client`:**
   ```powershell
   java -jar soa-client\target\soa-client-1.0.0.jar http://<IP_WIN_WSL>:8080
   ```

---

## 5. Bộ 4 kịch bản kiểm thử nghiệm thu

1. **Test 1 — Chứng thực chuẩn & Chống trùng lặp:**
   * Ở **Tab 1 (`1. Công chứng & Saga Rollback`)**, nhập nội dung hoặc chọn tệp và bấm **Gửi Công chứng Phân tán (Saga)** -> nhận `201 COMMITTED` kèm chứng thư RSA-2048.
   * Bấm gửi lại chính tài liệu đó lần thứ 2 -> `service-fingerprint` chặn trùng mã băm SHA-256 và trả về `409 CONFLICT` (`DUPLICATE_HASH`).
2. **Test 2 — Hoàn tác bù trừ khi gặp sự cố (`Saga Rollback`):**
   * Bấm **Dùng văn bản trực tiếp**, tích chọn **Giả lập sự cố Notary Service** rồi gửi -> Gateway bắt lỗi ở bước ký số, tự động gọi `storage.compensate(txId)` xóa tệp vật lý trên đĩa và `fingerprint.compensate(txId)` xóa bản ghi `PENDING`, trả về `503 COMPENSATED`.
3. **Test 3 — Cân bằng tải Round-Robin & Heartbeat Failover (3 giây):**
   * Mở thêm bản sao `storage-node-2` trên Windows ở cổng `2012`:
     ```powershell
     java -jar service-storage\target\service-storage-1.0.0.jar <IP_WSL> 1099 <IP_WIN_WSL> 2012 storage-node-2
     ```
   * Gửi liên tiếp 4 tài liệu -> Broker chia tải luân phiên 2–2 giữa `storage-node-1` và `storage-node-2`.
   * Nhấn `Ctrl + C` tắt nóng `storage-node-2` -> sau 3 giây, Broker phát hiện mất nhịp tim, bắn RMI Callback `NODE_DEAD` chuyển trạng thái node sang `DEAD` trên **Tab 3** và dồn 100% tải về `storage-node-1`.
4. **Test 4 — Xác minh tính toàn vẹn tệp:**
   * Chuyển sang **Tab 2 (`2. Xác minh Toàn vẹn & RSA-2048`)**, kiểm tra tài liệu gốc -> báo `XÁC MINH HỢP LỆ`.
   * Sửa 1 ký tự bất kỳ trong nội dung rồi bấm xác minh lại -> hệ thống cảnh báo `KHÔNG HỢP LỆ`.

---

## 6. Lưu ý quan trọng & Xử lý sự cố thường gặp

* **Tuyệt đối không dùng `localhost` hay `127.0.0.1`:** Java RMI nhúng IP của máy chủ vào bên trong Remote Stub. Nếu bind vào `127.0.0.1` trên WSL2, Windows Host sẽ gọi ngược vào chính `127.0.0.1` của Windows và gặp lỗi `Connection refused`. Luôn truyền IP thực của card mạng (`eth0` và `vEthernet (WSL)`).
* **Địa chỉ IP WSL2 thay đổi sau mỗi lần khởi động lại máy:** Mỗi khi reboot Windows hoặc chạy `wsl --shutdown`, dải IP nội bộ của WSL2 và `vEthernet (WSL)` sẽ được cấp phát lại. Nếu chạy thủ công, hãy lấy lại IP mới trước khi chạy; nếu dùng bộ script trong `scripts/`, hệ thống sẽ tự động dò IP mới.
* **Thứ tự khởi chạy bắt buộc:** Luôn bật **`soa-broker` (Port 1099)** đầu tiên và đợi khoảng 2 giây trước khi bật 3 dịch vụ nghiệp vụ để quá trình đăng ký (`Publish`) không bị lỗi kết nối.
* **Lỗi `bad interpreter` hoặc `\r` trên Linux:** Nếu tải tệp ZIP từ GitHub về Windows khiến file `.sh` bị đổi sang ký tự xuống dòng CRLF, chạy lệnh sau trước khi khởi động cụm WSL2:
  ```powershell
  wsl -e bash -c "sed -i 's/\r$//' scripts/*.sh && chmod +x scripts/*.sh"
  ```
* **Dữ liệu runtime & Cách làm sạch dữ liệu test:** Các tệp SQLite (`index.db`, `ledger.db`, `storage_meta.db`), cặp khóa RSA (`rsa_keys/`) và kho lưu trữ tệp (`storage_vault/`) được tự động sinh ra tại `~/soa-notary-data/` (trên WSL2) và `%USERPROFILE%\soa-notary-data\` (trên Windows). Để xóa sạch dữ liệu làm lại từ đầu, hãy tắt toàn bộ dịch vụ rồi xóa 2 thư mục `soa-notary-data` này.

---

## 7. Dừng toàn bộ hệ thống sau khi sử dụng

```powershell
wsl -e bash -c "pkill -f 'soa-broker|service-fingerprint|service-notary' || true"
Stop-Process -Name java,javaw -Force -ErrorAction SilentlyContinue
```