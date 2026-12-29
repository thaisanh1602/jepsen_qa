(ns jepsen.etcdlab.append
  "Bài append: giao dịch đọc và nối thêm vào nhiều danh sách. Bộ kiểm tra Elle suy ra
  thứ tự các giao dịch từ nội dung danh sách, rồi tìm vòng luẩn quẩn."
  (:require [jepsen [client :as client] [generator :as gen]]
            [jepsen.etcdlab.client :as c]
            [jepsen.tests.cycle.append :as append]))

(defn play
  "Diễn lại giao dịch trên lists (khóa -> danh sách). Trả về [lists-mới giao-dịch-đã-điền]."
  [lists txn]
  (reduce (fn [[lists done] [f k v]]
            (case f
              ;; Danh sách chưa có là [], không phải nil: nil nghĩa là "không biết"
              :r      [lists (conj done [:r k (get lists k [])])]
              :append [(update lists k (fnil conj []) v) (conj done [:append k v])]))
          [lists []]
          txn))

(defn run-txn!
  "Trả về giao dịch đã điền kết quả, hoặc nil nếu có người vừa sửa."
  [base txn check?]
  (let [path   #(str "append/" %)
        ks     (distinct (map second txn))
        snap   (c/definite #(c/snapshot! base (map path ks)))
        lists  (into {} (for [k ks] [k (vec (:value (snap (path k))))]))
        [lists' txn'] (play lists txn)
        writes (for [k (distinct (keep (fn [[f k]] (when (= f :append) k)) txn))]
                 [(path k) (lists' k)])]
    (when (or (empty? writes) (c/commit! base snap writes check?))
      txn')))

(defrecord AppendClient [base]
  client/Client
  (open!   [this _ node] (assoc this :base (c/url node 2379)))
  (setup!  [_ _])
  (invoke! [_ test {:keys [value] :as op}]
    (c/guard op :txn
      #(if-let [txn' (run-txn! base value (not= :no-compare (:bug test)))]
         (assoc op :type :ok :value txn')
         (assoc op :type :fail :error :conflict))))
  (teardown! [_ _])
  (close!    [_ _]))

(defn workload []
  (let [{:keys [generator checker]}
        (append/test {:key-count 6 :min-txn-length 1 :max-txn-length 4
                      :max-writes-per-key 32
                      :consistency-models [:strict-serializable]})]
    {:client    (->AppendClient nil)
     :generator (gen/stagger 1/40 generator)
     :checker   checker}))
