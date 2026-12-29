# Giai đoạn 3: tự viết bài register

**Xong khi:** sáu bài REG cho kết quả đúng mong đợi trong 3 vòng liên tiếp, và bạn giải thích được từng file.

## Đọc code theo thứ tự này

| Bước | File trong `test/src/jepsen` | Cần hiểu |
|---|---|---|
| 1 | `etcdlab/client.clj` | Đọc, ghi, CAS; hàm `error-type` quyết định `:fail` hay `:info` |
| 2 | `etcdlab/db.clj` | Chạy, giết (`KILL`), treo (`STOP`) và tiếp tục (`CONT`) etcd |
| 3 | `etcdlab/register.clj` | Generator: ai làm gì. Checker: kết luận thế nào |
| 4 | `etcdlab/faults.clj` | Chọn loại lỗi và node bị nhắm tới |
| 5 | `etcdlab.clj` | Ghép tất cả thành một bài test |

## Tự luyện

Muốn luyện thật thì xóa phần thân của một hàm rồi tự viết lại, chạy `lein test` để kiểm tra:

- [ ] `error-type`: nhìn bảng trong [cam-ket-etcd.md](cam-ket-etcd.md), không nhìn code cũ
- [ ] `cas!`
- [ ] `recoveries`: thời gian từ lúc cắt mạng đến lần ghi thành công đầu tiên

```powershell
docker compose exec control lein test
```

Test đơn vị dùng etcd giả nên không cần cụm thật, chạy khoảng một phút.

## Sáu bài REG

| Mã | Lỗi gây ra | Mong đợi |
|---|---|---|
| REG-01 | Không có | Đúng |
| REG-02 | Cắt mạng | Đúng |
| REG-03 | Giết và treo node | Đúng |
| REG-04 | Trộn mọi loại | Đúng |
| REG-05 | Cắt mạng, đọc tại chỗ | **Phải** tìm thấy dữ liệu cũ |
| REG-06 | Cắt trưởng nhóm | Đúng; đo thời gian phục hồi |

```powershell
docker compose up -d --wait
powershell -ExecutionPolicy Bypass -File scripts\run-tests.ps1 -Times 3
```
