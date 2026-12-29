# Giai đoạn 4 đến 8

Code đã có sẵn. Phần quan trọng là **bạn tự hiểu và tự làm lại được**. Dưới mỗi giai đoạn là việc nên tự làm.

## Giai đoạn 4: test chính bài test (nhóm CHK)

- [ ] Trước khi chạy, đoán kết quả của từng bài CHK và ghi ra giấy
- [ ] Đọc `faults.clj`: hàm `measure` đo gì, hàm `mismatch` so gì?
- [ ] Tự thêm một lỗi mới vào `bugs.clj`, ví dụ client đọc xong cộng thêm 1

Vì sao CHK-02 phải **treo quá nửa số node** mà không dùng cắt mạng? Lệnh ghi cần bị hết giờ nhưng sau đó vẫn được thực hiện. Khi quá nửa số node bị treo, trưởng nhóm vẫn giữ lệnh; lúc các node tỉnh lại, lệnh có thể được ghi tiếp.

## Giai đoạn 5: mất dữ liệu và giao dịch (nhóm SET, TXN)

- [ ] Vẽ ra giấy vì sao TXN-05 làm sai tổng tiền: hai người cùng đọc số dư cũ rồi cùng ghi
- [ ] Mở thư mục `elle` trong kết quả của TXN-06, xem Elle vẽ vòng luẩn quẩn nào
- [ ] Trả lời: vì sao hỏng ở bước đọc thì ghi `:fail`, hỏng ở bước ghi thì ghi `:info`?

## Giai đoạn 6: báo cáo

- [ ] Đọc [bao-cao.md](bao-cao.md) và tìm một chỗ bạn thấy kết luận chưa đủ chắc
- [ ] Đối chiếu với [báo cáo etcd 3.4.3 của Jepsen](https://jepsen.io/analyses/etcd-3.4.3)

## Giai đoạn 7: khóa, watch, vận hành (nhóm LCK, WAT, OPS)

- [ ] Vẽ dòng thời gian của LCK-02: A giữ khóa, A đứng hình, khóa hết hạn, B vào, A tỉnh lại
- [ ] Giải thích vì sao LCK-03 vẫn có hai người cùng tưởng mình giữ khóa mà không mất dữ liệu
- [ ] Trả lời: vì sao gia hạn khóa liên tục vẫn không cứu được khách bị đứng hình?

## Giai đoạn 8: CI và trình bày

- [ ] Mở tab Actions trên GitHub, xem workflow Test làm những bước nào
- [ ] Chạy tay workflow Nightly một lần, đọc bảng tổng hợp
- [ ] Quay video theo kịch bản trong [gioi-thieu.md](gioi-thieu.md)
