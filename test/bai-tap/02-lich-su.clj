;; BÀI 2 – ĐỌC LỊCH SỬ: ĐÚNG HAY SAI?
;; Với mỗi lịch sử, tự vẽ dòng thời gian ra giấy, rồi thay ___ bằng :dung hoặc :sai.
;;   docker compose exec control lein run -m clojure.main bai-tap/02-lich-su.clj
;; Máy chấm bằng chính thuật toán của Jepsen (Knossos).
;;
;; Mỗi dòng là [khách  loại  thao-tác  giá-trị], viết theo thứ tự thời gian.
;;   :invoke  bắt đầu      :ok    xong, chắc chắn đã thực hiện
;;   :info    không rõ     :fail  chắc chắn KHÔNG thực hiện
;; Lúc đầu chưa có dữ liệu, đọc ra :missing.
;;
;; Cách nghĩ: mỗi thao tác xảy ra tại MỘT thời điểm nằm giữa lúc bắt đầu và lúc xong.
;; Nếu chọn được thời điểm cho mọi thao tác sao cho mọi lần đọc đều hợp lý thì là :dung.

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

(cau 1 "Ghi rồi đọc" ___
     [0 :invoke :write 1]
     [0 :ok     :write 1]
     [1 :invoke :read  nil]
     [1 :ok     :read  1])

(cau 2 "Đọc lại giá trị trước" ___
     [0 :invoke :write 1]
     [0 :ok     :write 1]
     [0 :invoke :write 2]
     [0 :ok     :write 2]
     [1 :invoke :read  nil]
     [1 :ok     :read  1])

(cau 3 "Đọc trong lúc đang ghi" ___
     [0 :invoke :write 1]
     [0 :ok     :write 1]
     [0 :invoke :write 2]      ; ghi 2 bắt đầu, chưa xong
     [1 :invoke :read  nil]
     [1 :ok     :read  1]
     [0 :ok     :write 2])

(cau 4 "Thấy mới rồi lại thấy cũ" ___
     [0 :invoke :write 1]
     [0 :ok     :write 1]
     [0 :invoke :write 2]      ; vẫn chưa xong khi hai khách kia đọc
     [1 :invoke :read  nil]
     [1 :ok     :read  2]
     [2 :invoke :read  nil]
     [2 :ok     :read  1]
     [0 :ok     :write 2])

(cau 5 "Ghi xong mà không còn gì" ___
     [0 :invoke :write 1]
     [0 :ok     :write 1]
     [1 :invoke :read  nil]
     [1 :ok     :read  :missing])

(cau 6 "Hết giờ, lát sau mới thấy" ___
     [0 :invoke :write 1]
     [0 :ok     :write 1]
     [1 :invoke :write 2]
     [1 :info   :write 2]      ; hết giờ chờ, không rõ kết quả
     [2 :invoke :read  nil]
     [2 :ok     :read  1]
     [2 :invoke :read  nil]
     [2 :ok     :read  2])

(cau 7 "Như câu 6, client báo :fail" ___
     [0 :invoke :write 1]
     [0 :ok     :write 1]
     [1 :invoke :write 2]
     [1 :fail   :write 2]      ; client ghi nhầm "hết giờ" thành "thất bại"
     [2 :invoke :read  nil]
     [2 :ok     :read  1]
     [2 :invoke :read  nil]
     [2 :ok     :read  2])

(cau 8 "Ví dụ thật ở giai đoạn 1" ___
     [0 :invoke :write 3]
     [0 :ok     :write 3]
     [0 :invoke :write 0]
     [0 :ok     :write 0]
     [2 :invoke :read  nil]
     [2 :ok     :read  0]      ; n3 đọc
     [4 :invoke :read  nil]
     [4 :ok     :read  3])     ; n5 đọc
(shutdown-agents)
