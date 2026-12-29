# Giai đoạn 2: nền tảng

**Xong khi:** bạn giải thích được ví dụ ở phần 4 cho người khác mà không nhìn tài liệu.

- [ ] Làm bài 1: Clojure tối thiểu (17 câu)
- [ ] Đọc phần 1 đến 3 bên dưới
- [ ] Làm bài 2: đọc lịch sử (8 câu), vẽ ra giấy trước khi trả lời
- [ ] Tự nói lại phần 4, ghi âm khoảng 2 phút
- [ ] Trả lời các câu ở phần 5

Mở file bài tập, thay `___` bằng câu trả lời, lưu lại rồi chạy:

```powershell
docker compose up -d
docker compose exec control lein run -m clojure.main bai-tap/01-clojure.clj
docker compose exec control lein run -m clojure.main bai-tap/02-lich-su.clj
```

Các file nằm trong `test/bai-tap`. Đáp án ở `test/bai-tap/dap-an`, chỉ mở sau khi đã thử.

## 1. Linearizable là gì?

Mỗi thao tác có lúc bắt đầu và lúc xong. Hệ thống là linearizable nếu mỗi thao tác **như thể xảy ra tức thì tại một thời điểm nằm giữa hai lúc đó**.

Hệ quả cần nhớ:

- Ghi **đã xong** thì mọi lần đọc bắt đầu sau đó phải thấy giá trị đó hoặc mới hơn, ở bất kỳ node nào.
- Ghi **chưa xong** thì đọc ra giá trị cũ hay mới đều được.
- Một người đã thấy giá trị mới thì người đọc sau không được thấy lại giá trị cũ.

## 2. Đừng nhầm với serializable

| | Linearizable | Serializable |
|---|---|---|
| Nói về | Một giá trị | Giao dịch gồm nhiều giá trị |
| Yêu cầu | Đúng thứ tự thời gian thật | Kết quả giống như chạy lần lượt từng giao dịch, theo một thứ tự nào đó |
| Được đọc dữ liệu cũ không? | Không | Có thể |

Có cả hai thì gọi là **strict serializable**.

Tùy chọn `serializable` khi đọc của etcd nghĩa là node tự trả lời bằng dữ liệu nó đang có, không hỏi các node khác. Vì vậy nó nhanh hơn nhưng có thể cũ. Mặc định etcd đọc kiểu linearizable.

## 3. Vì sao cần quá nửa số node?

Cụm 5 node cần 3 node đồng ý mới ghi được. Hai nhóm 3 node bất kỳ luôn có chung ít nhất một node, nên nhóm sau luôn có người biết giá trị mới nhất.

- Chết 2 node: còn 3, vẫn chạy.
- Chết 3 node: còn 2, không ghi được và không đọc chuẩn được. etcd chọn **báo lỗi thay vì trả lời sai**.

## 4. Ví dụ cần giải thích được

Từ khoảng giây 13,3, mạng bị cắt thành hai nhóm: `n1 n2 n3` và `n4 n5`.

```text
thời gian      12,8          13,3        13,76       13,99       14,05
               |             |           |           |           |
n1 (nhóm 3)    ghi 3 xong    |           ghi 0 xong  |           |
n3 (nhóm 3)                  | CẮT MẠNG              đọc ra 0    |
n5 (nhóm 2)                  |                                   đọc ra 3  <- cũ
```

Khi kể lại, hãy trả lời đủ 4 ý:

1. Vì sao ghi 0 vẫn thành công dù mạng bị cắt?
2. Vì sao n5 trả 3?
3. Vì sao đây là vi phạm linearizable?
4. Vì sao đây không phải bug của etcd, và muốn hết lỗi thì làm gì?

<details><summary>Gợi ý trả lời (tự nói trước khi mở)</summary>

1. n1, n2, n3 là 3 trên 5 node, đủ quá nửa.
2. n5 không liên lạc được với nhóm kia nên chưa biết có giá trị 0. Với tùy chọn `serializable`, nó trả luôn dữ liệu đang có.
3. Ghi 0 xong lúc 13,76, còn lần đọc ở n5 bắt đầu sau đó mà vẫn thấy 3.
4. Tài liệu etcd nói trước kiểu đọc này có thể cũ. Bỏ tùy chọn đó thì n5 phải hỏi đa số; khi bị cắt mạng, nó báo lỗi thay vì trả 3.

</details>

## 5. Tự kiểm tra

1. Ghi bị hết giờ thì ghi nhận là `:ok`, `:fail` hay `:info`? Vì sao?
2. Đọc bị hết giờ thì sao ghi `:fail` lại an toàn?
3. Vì sao không được để kết quả đọc là `nil` khi khóa chưa có dữ liệu?
4. Test đạt có chứng minh etcd không có lỗi không?

<details><summary>Đáp án</summary>

1. `:info`. Lệnh có thể đã hoặc chưa thực hiện (bài 2, câu 6 và 7).
2. Đọc không làm thay đổi dữ liệu, nên bỏ qua nó không ảnh hưởng tới các thao tác khác.
3. Bộ kiểm tra coi `nil` là "không biết" và bỏ qua, nên mất dữ liệu cũng không bị phát hiện (bài 2, câu 5).
4. Không. Nó chỉ nói chưa tìm thấy lỗi trong những lần đã chạy.

</details>

## Đọc thêm

- [Linearizability](https://jepsen.io/consistency/models/linearizable) và [Serializability](https://jepsen.io/consistency/models/serializable) trên trang Jepsen
- [Cam kết của etcd](https://etcd.io/docs/v3.7/learning/api_guarantees/)
- [Clojure for the Brave and True](https://www.braveclojure.com/), các chương đầu
