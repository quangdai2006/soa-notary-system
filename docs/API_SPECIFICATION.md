# Đặc tả HTTP/1.1 Endpoints (SOA Gateway - Port 8080)
- `POST /api/notarize`: Nộp tài liệu công chứng (`fileName`, `author`, `contentBase64`, `simulateFailure`). Trả `201 Created` (`COMMITTED`), `409 Conflict` (`DUPLICATE_HASH`), hoặc `503 Service Unavailable` (`COMPENSATED`).
- `POST /api/verify`: Đối chiếu mã băm SHA-256 và xác thực chữ ký số RSA-2048.
- `GET /api/nodes`: Danh sách các node dịch vụ tại `soa-broker` và log sự kiện RMI Callback.
- `GET /api/metrics` & `GET /api/health`: Thống kê lưu lượng giao dịch và độ trễ trung bình.