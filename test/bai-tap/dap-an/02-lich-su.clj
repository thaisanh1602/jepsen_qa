;; ĐÁP ÁN BÀI 2, kèm lý do

(require '[jepsen.history :as h] '[knossos.linear :as linear] '[knossos.model :as model])
(def ___ ::chua-lam)
(defn cham [dong mo-hinh]
  (let [ops (map-indexed (fn [i [p t f v]]
                           {:index i :time i :process p :type t :f f :value v}) dong)]
    (if (true? (:valid? (linear/analysis mo-hinh (h/history ops)))) :dung :sai)))
(defn cau [so ten tra-loi & dong]
  (let [dung (cham dong (model/cas-register :missing))]
    (println (format "Câu %s %-34s %s" so ten
                     (cond (= tra-loi ___)  "CHƯA LÀM"
                           (= tra-loi dung) (str "ĐÚNG, lịch sử này " ({:dung "hợp lệ" :sai "có lỗi"} dung))
                           :else            "SAI, hãy vẽ lại dòng thời gian")))))

;; Đọc sau khi ghi xong và thấy đúng giá trị.
(cau 1 "Ghi rồi đọc" :dung
     [0 :invoke :write 1]
     [0 :ok     :write 1]
     [1 :invoke :read  nil]
     [1 :ok     :read  1])

;; Ghi 2 đã xong trước khi đọc bắt đầu, nên không được thấy 1 nữa. Đây là đọc dữ liệu cũ.
(cau 2 "Đọc lại giá trị trước" :sai
     [0 :invoke :write 1]
     [0 :ok     :write 1]
     [0 :invoke :write 2]
     [0 :ok     :write 2]
     [1 :invoke :read  nil]
     [1 :ok     :read  1])

;; Ghi 2 chưa xong, nên có thể nó xảy ra sau lần đọc.
(cau 3 "Đọc trong lúc đang ghi" :dung
     [0 :invoke :write 1]
     [0 :ok     :write 1]
     [0 :invoke :write 2]      ; ghi 2 bắt đầu, chưa xong
     [1 :invoke :read  nil]
     [1 :ok     :read  1]
     [0 :ok     :write 2])

;; Khách 1 thấy 2 nghĩa là ghi 2 đã xảy ra. Khách 2 đọc sau đó thì không được thấy 1.
(cau 4 "Thấy mới rồi lại thấy cũ" :sai
     [0 :invoke :write 1]
     [0 :ok     :write 1]
     [0 :invoke :write 2]      ; vẫn chưa xong khi hai khách kia đọc
     [1 :invoke :read  nil]
     [1 :ok     :read  2]
     [2 :invoke :read  nil]
     [2 :ok     :read  1]
     [0 :ok     :write 2])

;; Ghi 1 đã báo thành công nhưng biến mất. Đây là mất dữ liệu.
(cau 5 "Ghi xong mà không còn gì" :sai
     [0 :invoke :write 1]
     [0 :ok     :write 1]
     [1 :invoke :read  nil]
     [1 :ok     :read  :missing])

;; Hết giờ không có nghĩa là thất bại. Ghi 2 có thể xảy ra giữa hai lần đọc.
(cau 6 "Hết giờ, lát sau mới thấy" :dung
     [0 :invoke :write 1]
     [0 :ok     :write 1]
     [1 :invoke :write 2]
     [1 :info   :write 2]      ; hết giờ chờ, không rõ kết quả
     [2 :invoke :read  nil]
     [2 :ok     :read  1]
     [2 :invoke :read  nil]
     [2 :ok     :read  2])

;; Client nói chắc chắn không ghi, vậy số 2 ở đâu ra? Database không sai, client phân loại sai. Đây là báo động giả.
(cau 7 "Như câu 6, client báo :fail" :sai
     [0 :invoke :write 1]
     [0 :ok     :write 1]
     [1 :invoke :write 2]
     [1 :fail   :write 2]      ; client ghi nhầm "hết giờ" thành "thất bại"
     [2 :invoke :read  nil]
     [2 :ok     :read  1]
     [2 :invoke :read  nil]
     [2 :ok     :read  2])

;; Ghi 0 đã xong, n3 cũng đã thấy 0, vậy mà n5 vẫn trả 3. n5 đang bị cắt mạng nên không biết có giá trị mới.
(cau 8 "Ví dụ thật ở giai đoạn 1" :sai
     [0 :invoke :write 3]
     [0 :ok     :write 3]
     [0 :invoke :write 0]
     [0 :ok     :write 0]
     [2 :invoke :read  nil]
     [2 :ok     :read  0]      ; n3 đọc
     [4 :invoke :read  nil]
     [4 :ok     :read  3])     ; n5 đọc
;; Lỗ hổng tìm thấy ở giai đoạn 1: cùng lịch sử câu 5, nhưng ghi nil thay cho :missing.
;; Knossos coi nil là "không biết đọc được gì" nên bỏ qua, và mất dữ liệu lại thành "dung".
(println "Câu 5 nếu đọc ra nil:"
         (cham [[0 :invoke :write 1] [0 :ok :write 1] [1 :invoke :read nil] [1 :ok :read nil]]
               (model/cas-register)))
(shutdown-agents)
