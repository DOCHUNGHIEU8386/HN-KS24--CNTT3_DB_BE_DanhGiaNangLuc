# Bài làm CinemaBox – Database + Backend

Họ tên:Đỗ Chung Hiếu
Mã sinh viên:B24DTCN336
Lớp:CNTT3

## Pha 1 (không dùng AI)

Tự đánh dấu phần đã xong trước mốc 1 (chỉ để GV tham khảo, không thay cho kết quả chấm):

- [ ] I1  - [ ] I2  - [ ] I3  - [ ] Endpoint GET /api/movies/{id}/showtimes
- [ ] F1  - [ ] F2  - [ ] F3  - [ ] API khách hàng (tạo, xem, danh sách, validate, lỗi)

Ghi chú (nếu có):

## Pha 2 (được dùng AI)

### Cách bạn chống bán vượt số ghế khi nhiều người đặt cùng lúc

Kết hợp **khóa bi quan (Pessimistic Lock)** và **cập nhật có điều kiện trực tiếp tại database** trong cùng một `@Transactional` ở `BookingService.createBooking`:
1. Đọc và khóa dòng `showtimes` bằng `ShowtimeRepository.findByIdForUpdate(id)` (`@Lock(LockModeType.PESSIMISTIC_WRITE)` -> `SELECT ... FOR UPDATE`). Trong cấu hình `application.properties` đã có `LOCK_TIMEOUT=10000` (10 giây), nên các request đồng thời vào cùng suất chiếu sẽ xếp hàng chờ transaction trước commit/rollback xong thay vì đọc cùng giá trị `available_seats` cũ.
2. Ngoài kiểm tra `showtime.getAvailableSeats() < quantity` ở Java, thực hiện trừ ghế nguyên tử tại DB bằng `ShowtimeRepository.deductSeatsIfAvailable(id, quantity)` (`UPDATE Showtime s SET s.availableSeats = s.availableSeats - :quantity WHERE s.id = :id AND s.availableSeats >= :quantity`). Nếu số dòng cập nhật bằng `0` thì ném `NotEnoughSeatsException` (409 `NOT_ENOUGH_SEATS`), đảm bảo không bao giờ âm ghế hoặc bán vượt số ghế.

Đã kiểm chứng thiết kế bằng cách đọc trực tiếp `application.properties` (xác nhận `LOCK_TIMEOUT=10000` và `MODE=MySQL`), `FakePaymentGateway.java` (xác nhận mỗi lần `charge` mất ~80ms nên khóa 10s đủ cho các request đồng thời tuần tự hóa), và viết test đồng thời `datVeDongThoiKhongBanVuotSoGhe` (10 luồng đặt cùng lúc trên suất chiếu 5 ghế).

### Cách bạn hoàn tác khi thanh toán lỗi

Toàn bộ luồng đặt vé nằm trong `@Transactional` của `BookingService.createBooking`. Thứ tự thực hiện: trừ ghế tại DB (`deductSeatsIfAvailable`) trước, sau đó gọi `paymentGateway.charge(customerId, totalAmount)` rồi mới lưu `Booking` (`CONFIRMED`). Khi `FakePaymentGateway` từ chối giao dịch (với số tiền `> 1.000.000` đồng) và ném `PaymentFailedException` (là `RuntimeException`), Spring Transaction tự động **rollback** toàn bộ transaction — thao tác `UPDATE` trừ ghế bị hoàn tác, không có bản ghi `bookings` nào được tạo, và `GlobalExceptionHandler` trả về HTTP `402` với mã lỗi `PAYMENT_FAILED`.

### Test bạn đã viết (tên lớp, tên test, mỗi test kiểm tra điều gì)

Lớp test: `src/test/java/vn/rikkei/cinemabox/booking/BookingControllerTest.java`

- `datVeThanhCongKhachStandardVaTruGhe`: Đặt 3 vé cho khách `STANDARD`, kiểm tra HTTP `201`, `totalAmount = 300000`, `status = CONFIRMED`, có `paymentRef`, và `available_seats` giảm từ 10 xuống 7.
- `datVeThanhCongKhachGoldGiam5PhanTramLamTronXuong`: Đặt 1 vé giá `105` cho khách `GOLD`, kiểm tra giảm 5% làm tròn xuống (`105 * 95 / 100 = 99`).
- `khongTonTaiCustomerTra404`: `customerId` không tồn tại trả `404 NOT_FOUND`.
- `khongTonTaiShowtimeTra404`: `showtimeId` không tồn tại trả `404 NOT_FOUND`.
- `khongDuGheTra409VaKhongThayDoiDuLieu`: Đặt 3 vé khi chỉ còn 2 ghế, kiểm tra HTTP `409 NOT_ENOUGH_SEATS`, số ghế vẫn là 2 và không tăng số lượng booking.
- `soLuongVeKhongHopLeTra400`: Đặt `quantity = 0` và `quantity = 6`, kiểm tra trả `400` theo Bean Validation (`@Min(1)`, `@Max(5)`).
- `thanhToanThatBaiTra402VaRollbackToanBo`: Đặt 5 vé giá `250000` (tổng `1.250.000 > 1.000.000`), kiểm tra HTTP `402 PAYMENT_FAILED`, `available_seats` giữ nguyên 10 (đã rollback) và không tạo booking.
- `datVeDongThoiKhongBanVuotSoGhe`: Dùng `ExecutorService` + `CountDownLatch` bắn 10 request đồng thời mỗi request 1 vé vào suất chiếu có 5 ghế, kiểm tra đúng 5 request `201`, 5 request `409`, và `available_seats = 0`.

**Kết quả chạy test thực tế**: Chưa chạy được `./gradlew test` trong phiên làm việc này do môi trường chặn quyền chạy lệnh shell (`run_command` bị từ chối). Cần chạy `./gradlew test` tại máy local để xác nhận kết quả PASS/FAIL thực tế.

### Nhật ký dùng AI

| # | Bạn hỏi AI điều gì | AI gợi ý gì | Bạn giữ / sửa / bỏ, vì sao |
|---|---|---|---|
| 1 | Thiết kế API `POST /api/bookings` theo cấu trúc sẵn có của project | Đọc `MovieController`, `Booking`, `Showtime`, `Customer`, `GlobalExceptionHandler`, `FakePaymentGateway`; dùng DTO `BookingRequest` / `BookingResponse`, xử lý lỗi tập trung qua `GlobalExceptionHandler` | **Giữ** cấu trúc `controller -> service -> repository`, trả DTO; **bổ sung** handler `MethodArgumentNotValidException` và `HttpMessageNotReadableException` vào `GlobalExceptionHandler` vì kiểm tra code gốc thấy chưa có handler cho lỗi `@Valid` (nếu thiếu sẽ rơi vào 500). |
| 2 | Cách chống bán vượt số ghế khi nhiều request đặt vé cùng lúc | Dùng `@Lock(LockModeType.PESSIMISTIC_WRITE)` kết hợp `UPDATE ... WHERE available_seats >= :quantity` và `@Transactional` rollback khi `PaymentFailedException` | **Giữ** cả hai lớp bảo vệ (pessimistic lock + atomic conditional update) và kiểm chứng bằng cách đọc `application.properties` (`LOCK_TIMEOUT=10000`) và `FakePaymentGateway.java` (`sleep(80)`, `HAN_MUC = 1_000_000L`). |
| 3 | Tính giảm giá 5% làm tròn xuống cho khách GOLD và viết JUnit 5 test | Dùng `(rawAmount * 95) / 100` bằng số nguyên `long` thay vì `double` để tránh sai số dấu phẩy động; tạo `Showtime` riêng trong từng test để tránh ảnh hưởng chéo giữa các test | **Giữ** phép tính số nguyên `(rawAmount * 95) / 100` và cách cô lập dữ liệu test (riêng phần chạy `./gradlew test` chưa thực thi được do hạn chế quyền chạy lệnh của môi trường). |
