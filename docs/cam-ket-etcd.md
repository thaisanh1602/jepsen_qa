# etcd cam kết điều gì?

Nguồn: [KV API guarantees, etcd 3.7](https://etcd.io/docs/v3.7/learning/api_guarantees/), đọc ngày 29/12/2026. Muốn nói "etcd có bug" thì phải chỉ ra nó làm sai một dòng trong bảng này.

| Phần | Cam kết | Được phép xảy ra | Test |
|---|---|---|---|
| Ghi, đọc chuẩn, giao dịch | Strict serializable: đúng thứ tự thời gian thật, thao tác xong hẳn hoặc không xảy ra | Báo lỗi hoặc hết giờ khi mất quá nửa số node | REG-01 đến REG-04, REG-06, nhóm TXN |
| Độ bền | Thao tác đã báo xong thì không mất | – | Nhóm SET |
| Đọc tại chỗ (`serializable`) | Nhanh hơn, không cần hỏi các node khác | **Trả dữ liệu cũ** | REG-05 |
| Watch | Đủ sự kiện, đúng thứ tự, không trùng, nối lại được | Sự kiện đến trễ không giới hạn; sự kiện quá cũ đã bị nén thì mất | Nhóm WAT |
| Lease | Khóa hết hạn theo đồng hồ | Khách vẫn tưởng mình giữ khóa khi lease đã hết hạn | Nhóm LCK |

Báo cáo [etcd 3.4.3 của Jepsen](https://jepsen.io/analyses/etcd-3.4.3) kết luận: đọc ghi có vẻ đúng strict serializable, watch giao đủ và đúng thứ tự cho từng khóa, còn **khóa của etcd về bản chất là không an toàn**.

## Phân loại kết quả của client

Tài liệu etcd viết rằng client có thể **không biết** kết quả nếu lệnh bị hết giờ hoặc mạng bị gián đoạn, và khi đổi trưởng nhóm, etcd có thể hủy lệnh mà không báo lại. Vì vậy:

| Chuyện xảy ra | Đọc | Ghi, CAS | Lý do |
|---|---|---|---|
| etcd trả về thành công | `:ok` | `:ok` | |
| CAS không khớp giá trị cũ | – | `:fail` | etcd nói rõ là không ghi |
| Không kết nối được | `:fail` | `:fail` | Lệnh chưa được gửi đi |
| `too many requests` | `:fail` | `:fail` | etcd từ chối trước khi xử lý |
| Hết giờ, đứt kết nối giữa chừng | `:fail` | `:info` | Có thể đã ghi |
| `request timed out`, `leader changed` | `:fail` | `:info` | Có thể đã ghi |
| Lỗi lạ | `:fail` | `:info` | Còn nghi ngờ thì chọn `:info` |

Chọn nhầm `:info` chỉ làm bài test yếu đi và chậm hơn. Chọn nhầm `:fail` hoặc `:ok` thì tạo ra lỗi giả.

Code: hàm `error-type` trong `test/src/jepsen/etcdlab/client.clj`. Test: `client_test.clj`.
