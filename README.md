# Kiểm thử tính nhất quán của etcd bằng Jepsen

[![Test](https://github.com/thaisanh1602/jepsen_qa/actions/workflows/test.yml/badge.svg)](https://github.com/thaisanh1602/jepsen_qa/actions/workflows/test.yml)

Một cơ sở dữ liệu chạy trên nhiều máy có mất dữ liệu, hoặc trả dữ liệu cũ, khi mạng bị cắt hay máy bị chết không? Bộ test này trả lời câu hỏi đó cho [etcd](https://etcd.io) 3.7.5, nơi Kubernetes lưu toàn bộ cấu hình.

Nhiều khách đọc ghi cùng lúc vào cụm 5 node trong khi bộ test cố ý gây lỗi. Jepsen ghi lại mọi thao tác, rồi dùng thuật toán để tìm mâu thuẫn.

**Kết quả:** xem [báo cáo phân tích](docs/bao-cao.md).

## Bộ test

| Nhóm | Câu hỏi |
|---|---|
| REG | Nhiều người đọc ghi một giá trị, có ai đọc phải dữ liệu cũ không? |
| SET | Dữ liệu đã báo ghi xong có bị mất không, kể cả khi giết cả 5 node? |
| TXN | Giao dịch trên nhiều khóa có đúng không? Tổng tiền có đổi không? |
| LCK | Khóa có thời hạn có bảo vệ được dữ liệu không? |
| WAT | Người theo dõi có nhận đủ sự kiện, đúng thứ tự không? |
| OPS | Bớt, thêm node và nén lịch sử có làm sai dữ liệu không? |
| CHK | **Bản thân bài test có đáng tin không?** |

## Vì sao tin được kết quả?

- **Cố ý cài lỗi:** nhóm CHK và các bài SET-05, TXN-05, TXN-06, WAT-03 cài lỗi vào chính bài test. Script báo hỏng nếu lỗi đó **không** bị phát hiện, hoặc bị phát hiện vì lý do khác.
- **Đo lỗi thật:** sau mỗi lần cắt mạng hay giết node, bài test tự kiểm tra kết nối giữa mọi cặp node và trạng thái etcd. Nói đã cắt mà mạng vẫn thông thì bài test báo sai.
- **Không kết luận vội:** quá ít thao tác, hoặc không có lỗi nào xảy ra, thì kết quả là "chưa đủ để kết luận", không phải "đạt".

## Cách chạy

Cần Docker Desktop và còn khoảng 3 GB RAM trống. Mở PowerShell:

```powershell
git clone https://github.com/thaisanh1602/jepsen_qa.git
cd jepsen_qa
docker compose build
docker compose up -d --wait
docker compose exec control lein deps        # chỉ lần đầu, vài phút
docker compose exec control lein test        # test đơn vị, khoảng 1 phút

powershell -ExecutionPolicy Bypass -File scripts\run-tests.ps1 -Only REG
```

| Tùy chọn | Ý nghĩa |
|---|---|
| `-Only REG,CHK-01` | Chạy một nhóm hoặc một bài. Bỏ trống thì chạy tất cả |
| `-Times 3` | Lặp lại 3 vòng |
| `-Seconds 60` | Số giây gây lỗi mỗi bài |

Mã thoát của mỗi bài: 0 là dữ liệu đúng, 1 là tìm thấy sai, 2 là chưa đủ để kết luận, 255 là bài test bị hỏng.

## Xem kết quả

```powershell
docker compose exec -d control lein run serve                          # mở http://localhost:8480
docker compose exec -T control lein run -m clojure.main bao-cao.clj    # bảng tổng hợp
```

Trong mỗi lần chạy: `latency-raw.png` là độ trễ (vùng tô màu là lúc gây lỗi), `timeline.html` là từng thao tác, `linear.svg` hoặc thư mục `elle` chỉ có khi tìm thấy mâu thuẫn.

## Code

| File trong `test/src/jepsen` | Việc |
|---|---|
| `etcdlab.clj` | Ghép các phần thành bài test, nhận tùy chọn |
| `etcdlab/client.clj` | Gọi API v3 và phân loại kết quả: xong, thất bại hay không rõ |
| `etcdlab/db.clj` | Chạy, giết, treo etcd |
| `etcdlab/faults.clj`, `ops.clj` | Gây lỗi và đo bằng chứng |
| `etcdlab/register.clj`, `set.clj`, `append.clj`, `bank.clj`, `lock.clj`, `watch.clj` | Từng bài test |
| `etcdlab/bugs.clj` | Các lỗi cố ý cài vào bài test |

## CI

- **Test:** chạy mỗi lần push. Test đơn vị, REG-02 phải đúng, REG-05 phải bị bắt lỗi.
- **Nightly:** chạy mọi nhóm lúc 2 giờ sáng, mỗi bài gây lỗi 3 phút (một số bài có thời lượng riêng).

## Tài liệu

- [etcd cam kết điều gì](docs/cam-ket-etcd.md) và [báo cáo phân tích](docs/bao-cao.md)
- Tự học: [giai đoạn 2](docs/giai-doan-2.md), [giai đoạn 3](docs/giai-doan-3.md), [giai đoạn 4 đến 8](docs/giai-doan-4-8.md)
- [Bài giới thiệu dự án](docs/gioi-thieu.md)

## Dọn dẹp và an toàn

`docker compose stop` để tạm dừng, `docker compose down -v` để xóa cụm (kết quả trong `test/store` vẫn còn).

Mật khẩu `root` trong `node/Dockerfile` chỉ dùng trong mạng Docker riêng; cổng SSH không mở ra ngoài. Bộ test giết tiến trình và chặn mạng, nên **không trỏ vào máy có dữ liệu thật**.
