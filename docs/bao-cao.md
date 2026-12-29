# Báo cáo: etcd 3.7.5 có giữ đúng dữ liệu khi gặp lỗi không?

> **Bản sơ bộ, 29/12/2026.** Mỗi bài mới gây lỗi 30–120 giây. Nhóm REG chạy 3 vòng, các nhóm khác chỉ có 1 lần chạy được tính. Đợt chạy dài (mỗi bài gây lỗi ít nhất 5 lần, mỗi lần 2–5 phút) chưa làm.

## Tóm tắt

- **Chưa tìm thấy lỗi nào của etcd** trong các cam kết đã thử: đọc ghi chuẩn, giao dịch, độ bền khi tiến trình bị giết, watch, thêm bớt node và nén lịch sử.
- **Đọc tại chỗ (`serializable`) trả về dữ liệu cũ** khi mạng bị cắt, ở cả 3 vòng. Đây là hành vi tài liệu etcd đã báo trước, không phải bug.
- **Khóa có thời hạn không tự bảo vệ được dữ liệu.** Khi khách bị đứng hình lâu hơn thời hạn khóa, 148 trên 189 phần tử đã báo ghi xong bị mất. Thêm số thứ tự khóa (fencing) thì không mất phần tử nào.
- **Bài test phát hiện được cả 8 trường hợp cố ý làm sai,** gồm 7 lỗi cài vào bài test và 1 lần chạy quá ngắn.

"Chưa tìm thấy lỗi" không có nghĩa là "không có lỗi".

## Hệ thống và cách thử

| Phần | Chi tiết |
|---|---|
| Hệ thống | etcd 3.7.5, 5 node, mỗi node một container Docker trên **cùng một máy** |
| Công cụ | Jepsen 0.3.16, Knossos (đọc ghi một khóa), Elle (giao dịch) |
| Khách | 10 luồng, gọi API v3 dạng JSON, mỗi luồng gắn với một node |
| Lỗi gây ra | Cắt mạng, cắt trưởng nhóm, giết (`SIGKILL`), giết cả 5 node, treo (`SIGSTOP`), bớt/thêm node, nén lịch sử |

Các cam kết được dùng để đối chiếu nằm trong [cam-ket-etcd.md](cam-ket-etcd.md).

Lệnh ghi bị hết giờ được ghi là "không rõ", vì có thể nó đã được thực hiện. Sau mỗi lần gây lỗi, bài test thử kết nối giữa mọi cặp node và xem trạng thái tiến trình etcd, rồi so với lỗi đã yêu cầu.

## Kết quả

"Thành công" là số thao tác có kết quả chắc chắn; với REG là số của từng vòng.

### Đọc ghi một khóa

| Mã | Lỗi | Thành công | Kết quả |
|---|---|---|---|
| REG-01 | Không có | 459 / 482 / 460 | Đúng |
| REG-02 | Cắt mạng | 454 / 483 / 423 | Đúng |
| REG-03 | Giết, treo node | 384 / 467 / 397 | Đúng |
| REG-04 | Trộn mọi loại | 339 / **154** / 333 | Đúng; vòng 2 có quá ít thao tác để kết luận |
| REG-05 | Cắt mạng, đọc tại chỗ | 475 / 420 / 457 | Dữ liệu cũ ở cả 3 vòng, như dự đoán |
| REG-06 | Cắt trưởng nhóm | 441 / 438 / 413 | Đúng; ghi lại được sau 0,2–2,5 giây |

Ba vòng REG chạy trước khi có bước tự đo bằng chứng lỗi. Việc cắt mạng ở đó chỉ dựa vào nhật ký Jepsen và độ trễ, nên cần chạy lại bằng code hiện tại.

### Độ bền và giao dịch

| Mã | Lỗi | Thành công | Kết quả |
|---|---|---|---|
| SET-01 | Cắt mạng | 521 | Không mất phần tử nào |
| SET-02 | Giết node | 556 | Không mất phần tử nào |
| SET-03 | Giết cả 5 node, 17 lần | 960 | Không mất phần tử nào |
| TXN-01 | Không có | 949 | Không thấy mâu thuẫn |
| TXN-02 | Cắt mạng | 897 | Không thấy mâu thuẫn |
| TXN-03 | Trộn mọi loại | 663 | Không thấy mâu thuẫn |
| TXN-04 | Chuyển tiền, cắt mạng | 962 | Tổng tiền đúng trong cả 533 lần đọc |

### Khóa, watch, vận hành

| Mã | Tình huống | Kết quả |
|---|---|---|
| LCK-01 | Khóa, không gây lỗi | 355 lần thêm, không mất |
| LCK-02 | Khách đứng hình 48 lần | **Mất 148 / 189**; 180 lần hai khách cùng tưởng mình giữ khóa |
| LCK-03 | Như trên, có fencing | Không mất; 23 lần ghi của người giữ khóa cũ bị từ chối. Mới có 36 lần thêm thành công nên bằng chứng còn yếu |
| WAT-01 | Watch, không gây lỗi | 5 người theo dõi nhận đủ 492 sự kiện, đúng thứ tự |
| WAT-02 | Watch, 9 lần gây lỗi | Nhận đủ 274 sự kiện, đúng thứ tự |
| OPS-01 | Bớt, thêm node | 712 thao tác, 5 lần đổi thành viên, dữ liệu đúng |
| OPS-02 | Nén lịch sử | 465 thao tác, 5 lần nén, dữ liệu đúng |

### Bài test có đáng tin không?

| Mã | Điều cố ý làm sai | Bài test phản ứng |
|---|---|---|
| CHK-00 | Không có (đối chứng) | Đúng: 673 thao tác, 6 lần treo quá nửa số node |
| CHK-01 | Hết giờ mà ghi là thành công | Phát hiện |
| CHK-02 | Hết giờ mà ghi là thất bại | Phát hiện |
| CHK-03 | Nói đã cắt mạng nhưng không cắt | Phát hiện |
| CHK-04 | Chạy quá ngắn, 35 thao tác | Từ chối kết luận |
| SET-05 | Quên ghi vài phần tử | Phát hiện, thiếu 6 phần tử |
| TXN-05 | Chuyển tiền không so số dư | Phát hiện, sai 527 / 560 lần đọc |
| TXN-06 | Giao dịch append không so sánh | Phát hiện |
| WAT-03 | Watch nối lại sai chỗ | Phát hiện |

## Ví dụ: một lần đọc dữ liệu cũ (REG-05, vòng 3)

Mạng đang bị cắt: `n1`, `n5` ở một bên; `n2`, `n3`, `n4` ở bên kia và chiếm đa số. Các dòng dưới đây lấy từ lịch sử của khóa 1.

| Giây thứ | Node | Chuyện xảy ra |
|---|---|---|
| 9,717 | n4 | Ghi `3`: **thành công** |
| 9,773 | n3 | Ghi `0`: **thành công** |
| 9,782 | n4 | Đổi `0` thành `0`: **thành công** |
| 9,819 → 9,838 | n1 | Đọc: **"khóa chưa có dữ liệu"** |
| 9,839 → 9,862 | n2 | Đọc: `0`, đúng |

Lần đọc ở `n1` bắt đầu sau khi cả ba lệnh ghi đã xong, nhưng vẫn không thấy gì. Node này bị cô lập và trả lời bằng bản dữ liệu của riêng nó. Với cách đọc mặc định, node phải xác nhận với đa số trước khi trả lời, nên khi bị cô lập nó sẽ báo lỗi chứ không trả dữ liệu cũ.

![Độ trễ của REG-05, vùng tô màu là lúc mạng bị cắt](anh/reg-05-do-tre.png)

Trong vùng bị cắt mạng, nhiều lệnh ghi hết giờ ở mức 2 giây (dấu màu cam), còn lệnh đọc tại chỗ vẫn nhanh. Đó là sự đánh đổi: nhanh và luôn trả lời, nhưng có thể cũ.

## Lỗi đã gặp trong chính bài test

| Lỗi | Hậu quả | Cách sửa |
|---|---|---|
| Khóa chưa có dữ liệu được ghi là `nil`, Knossos hiểu là "không biết" và bỏ qua | Mất hẳn dữ liệu mà test vẫn đạt | Ghi rõ là `:missing`. Trên cùng một lịch sử: trước khi sửa là đạt, sau khi sửa là không đạt |
| Node bị cắt mạng có quá ít lệnh đọc | Dễ bỏ sót dữ liệu cũ | Dành riêng 5 luồng chỉ đọc, chia đều các node |
| Quá nhiều lệnh "không rõ" trên một khóa (CHK-00) | Bộ kiểm tra không kết luận được | Đổi khóa sớm hơn, sau 40 thao tác |

## Giới hạn

- **Thời gian chạy ngắn, ít lần lặp.** Lỗi hiếm gặp có thể chưa lộ ra.
- **Tải thấp,** khoảng vài chục thao tác mỗi giây.
- **Giết tiến trình không phải mất điện.** Hệ điều hành vẫn giữ dữ liệu chưa xuống đĩa, nên SET-03 chưa chứng minh được độ bền khi mất điện.
- **Chưa thử** lệch đồng hồ, hỏng đĩa, mạng chậm hoặc mất gói.
- **Cả 5 node ở trên một máy,** khác với môi trường thật.

## Chạy lại

```powershell
powershell -ExecutionPolicy Bypass -File scripts\run-tests.ps1
```

Lỗi được gây ra ngẫu nhiên nên số thao tác mỗi lần sẽ khác. Kết luận đúng hay sai của từng bài thì phải như trên.
