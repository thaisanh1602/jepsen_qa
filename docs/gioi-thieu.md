# Giới thiệu dự án

## Bài nói 2 phút

> Em kiểm thử etcd, cơ sở dữ liệu mà Kubernetes dùng để lưu cấu hình. Câu hỏi là: khi mạng bị cắt hoặc máy chết, dữ liệu có còn đúng không?
>
> Em dựng cụm 5 node bằng Docker và dùng Jepsen. Nhiều khách đọc ghi cùng lúc trong khi em cắt mạng, giết và treo node. Vì chạy song song nên không biết trước đáp án. Jepsen ghi lại toàn bộ lịch sử thao tác, rồi tìm xem có thứ tự nào giải thích được không.
>
> Với cách đọc mặc định, em chưa tìm thấy lỗi. Với kiểu đọc nhanh `serializable`, bài test bắt được dữ liệu cũ, đúng như tài liệu etcd đã báo trước.
>
> Phần em tâm đắc nhất là **kiểm tra chính bài test**. Lúc đầu có một lần bài test bỏ sót dữ liệu cũ. Em xem lại lịch sử và thấy node bị cắt mạng trả về "không có gì", mà bộ kiểm tra lại coi đó là "không biết" nên bỏ qua. Nghĩa là nếu mất hẳn dữ liệu thì test vẫn xanh. Em sửa, rồi chạy lại trên đúng lịch sử cũ để chứng minh: trước khi sửa là đạt, sau khi sửa là không đạt.
>
> Từ đó em cố ý cài lỗi vào bài test và yêu cầu nó phải tự phát hiện.

Chỉ kể phần bạn đã hiểu và tự giải thích được. Nếu có dùng AI để viết code, hãy nói thật khi được hỏi.

## Câu hỏi dễ gặp

| Câu hỏi | Ý chính |
|---|---|
| Linearizable là gì? | Ghi xong rồi thì ai đọc sau đó cũng phải thấy, ở mọi node |
| Hết giờ chờ thì tính là thành công hay thất bại? | Không cái nào: không biết. Tính nhầm sẽ tạo lỗi giả |
| Test đạt là etcd không có lỗi? | Không. Chỉ là chưa tìm thấy trong những lần đã chạy |
| Làm sao biết mạng thật sự bị cắt? | Sau mỗi lần cắt, thử kết nối giữa mọi cặp node và so với điều đã yêu cầu |
| Vì sao khóa có thời hạn không an toàn? | Khách bị đứng hình lâu hơn thời hạn vẫn tưởng mình giữ khóa. Sửa bằng số thứ tự khóa (fencing) |
| Chưa test gì? | Lệch đồng hồ, hỏng đĩa, mất điện. Giết tiến trình không giống mất điện, vì hệ điều hành vẫn giữ dữ liệu chưa xuống đĩa |

## Kịch bản video 3–5 phút

1. **0:00** Nêu câu hỏi, chỉ sơ đồ cụm 5 node.
2. **0:30** Chạy `run-tests.ps1 -Only REG-02,REG-05`. Trong lúc chờ, giải thích hai kiểu đọc.
3. **2:00** Mở báo cáo của REG-05: `latency-raw.png` có vùng cắt mạng, rồi `linear.svg` chỉ ra lần đọc sai.
4. **3:00** Kể lần bài test bỏ sót lỗi và cách sửa.
5. **4:00** Mở bảng kết quả trong `docs/bao-cao.md`, nói rõ giới hạn.
