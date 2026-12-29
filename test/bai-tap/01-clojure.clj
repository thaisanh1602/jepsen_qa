;; BÀI 1 – CLOJURE TỐI THIỂU
;; Thay từng dấu ___ bằng câu trả lời, lưu file rồi chạy (trong thư mục jepsen-etcd-lab):
;;   docker compose exec control lein run -m clojure.main bai-tap/01-clojure.clj
;; Câu chưa làm sẽ hiện "CHƯA LÀM". Đáp án ở bai-tap/dap-an, chỉ xem sau khi đã thử.

(require '[clojure.string :as str])
(def ___ ::chua-lam)
(def ket-qua (atom {}))
(defmacro cau [so bieu-thuc tra-loi]
  `(let [dung# ~bieu-thuc
         ban#  ~tra-loi
         kq#   (cond (= ban# ___) "CHƯA LÀM" (= ban# dung#) "ĐÚNG" :else "SAI")]
     (swap! ket-qua update kq# (fnil inc 0))
     (println (format "Câu %-2s %s" ~so kq#))))

;; Gọi hàm: tên hàm đứng ĐẦU trong ngoặc. Java viết max(3, 5), Clojure viết (max 3 5).
(cau 1 (max 3 5) ___)

;; Toán tử cũng là hàm: (+ 1 2) nghĩa là 1 + 2.
(cau 2 (+ 1 (* 2 3)) ___)

;; Từ bắt đầu bằng dấu hai chấm là keyword, một dạng nhãn: :read, :ok.
;; Map viết {khóa giá-trị}. Dùng keyword như hàm để lấy giá trị.
(def op {:process 4 :type :invoke :f :read :value nil})
(cau 3 (:f op) ___)
(cau 4 (:process op) ___)

;; Không có khóa đó thì nhận nil, tức là "không có gì", không báo lỗi.
(cau 5 (:khong-co op) ___)

;; assoc trả về map MỚI có thêm hoặc đổi khóa. Map cũ không hề thay đổi.
;; Client của Jepsen dùng cách này để trả kết quả: (assoc op :type :ok)
(cau 6 (:type (assoc op :type :ok)) ___)
(cau 7 (do (assoc op :type :ok) (:type op)) ___)

;; let đặt tên cho giá trị, chỉ dùng được bên trong ngoặc của nó.
(cau 8 (let [a 2, b (* a 10)] (+ a b)) ___)

;; Tách vector thành nhiều tên cùng lúc. Trong client có [[k v] value] và [[old new] v].
(cau 9 (let [[old new] [3 7]] new) ___)

;; defn định nghĩa hàm. Biểu thức cuối cùng là giá trị trả về, không cần return.
(defn url [node port] (str "http://" node ":" port))
(cau 10 (url "n1" 2379) ___)

;; case chọn nhánh theo giá trị. Trong client: (case f :read ... :write ... :cas ...)
(cau 11 (case :write :read "đọc" :write "ghi") ___)

;; if: (if điều-kiện khi-đúng khi-sai). Chỉ false và nil bị coi là sai.
(cau 12 (if nil :ok :fail) ___)

;; map áp dụng hàm cho từng phần tử. #(...) là hàm viết tắt, % là tham số.
(cau 13 (map #(* % 2) [1 2 3]) ___)

;; ->> đưa kết quả mỗi bước vào CUỐI bước sau. Đọc từ trên xuống như dây chuyền.
(cau 14 (->> [1 2 3 4] (filter even?) (map inc)) ___)

;; some-> đi qua từng bước, gặp nil thì dừng và trả nil.
(cau 15 (some-> {:kvs [{:value "8"}]} :kvs first :value parse-long) ___)
(cau 16 (some-> {} :kvs first :value parse-long) ___)

;; or trả giá trị đầu tiên không phải nil hoặc false.
;; Chính dòng này đã bịt lỗ hổng "đọc ra nil nên bị bỏ qua" ở giai đoạn 1.
(cau 17 (or (some-> {} :kvs first :value parse-long) :missing) ___)

(println (str/join ", " (map (fn [[k v]] (str k ": " v)) @ket-qua)))
