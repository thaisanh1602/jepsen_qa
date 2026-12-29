(ns jepsen.etcdlab.register
  "Bài register: một giá trị, nhiều người đọc ghi cùng lúc."
  (:require [jepsen [checker :as checker] [client :as client] [generator :as gen]
                    [history :as h] [independent :as independent]]
            [jepsen.checker.timeline :as timeline]
            [jepsen.etcdlab.client :as c]
            [knossos.model :as model]))

;; ---------- Client ----------
(defn read! [base k serializable?]
  ;; Knossos coi nil là "không biết đọc được gì" và bỏ qua. Vì vậy khóa chưa có
  ;; dữ liệu phải ghi rõ là :missing, nếu không mất dữ liệu cũng không bị phát hiện.
  (or (some-> (c/call! base "kv/range" {:key (c/b64 k) :serializable (boolean serializable?)})
              :kvs first :value c/unb64)
      :missing))

(defn write! [base k v]
  (c/call! base "kv/put" {:key (c/b64 k) :value (c/b64 v)}))

(defn cas!
  "Chỉ ghi new nếu giá trị hiện tại là old. Trả về true nếu đã ghi."
  [base k old new]
  (boolean (:succeeded
    (c/call! base "kv/txn"
           {:compare [{:key (c/b64 k) :target "VALUE" :result "EQUAL" :value (c/b64 old)}]
            :success [{:request_put {:key (c/b64 k) :value (c/b64 new)}}]}))))

(defn run-op
  "Chạy một thao tác và trả về op đã có :type."
  [base serializable? {:keys [f value] :as op}]
  (let [[k v] value]
    (c/guard op f
      #(case f
         :read  (assoc op :type :ok
                          :value (independent/tuple k (read! base k serializable?)))
         :write (do (write! base k v) (assoc op :type :ok))
         :cas   (let [[old new] v]
                  (assoc op :type (if (cas! base k old new) :ok :fail)))))))

(defrecord RegisterClient [base]
  client/Client
  (open!     [this _ node] (assoc this :base (c/url node 2379)))
  (setup!    [_ _])
  (invoke!   [_ test op] (run-op base (:serializable test) op))
  (teardown! [_ _])
  (close!    [_ _]))

;; ---------- Generator ----------
(defn r   [_ _] {:f :read})
(defn w   [_ _] {:f :write :value (rand-int 5)})
(defn cas [_ _] {:f :cas :value [(rand-int 5) (rand-int 5)]})

(defn generator
  "10 luồng mỗi khóa: 5 luồng ghi, 5 luồng chỉ đọc, mỗi node có đủ hai loại.
  Nhờ vậy node bị cắt mạng vẫn đọc trong khi luồng ghi của nó đang chờ.
  Đổi khóa sau ops-per-key thao tác: càng nhiều thao tác không rõ kết quả trên
  một khóa thì việc kiểm tra càng lâu, có khi không kết luận được."
  [ops-per-key]
  (independent/concurrent-generator
    10 (range)
    (fn [_] (->> (gen/reserve 5 (gen/mix [w cas]) r)
                 (gen/stagger 1/20)
                 (gen/limit ops-per-key)))))

;; ---------- Checker ----------
(defn recoveries
  "Với mỗi lần cắt mạng: bao nhiêu mili giây sau thì có lệnh ghi mới thành công?
  Chỉ tính lệnh BẮT ĐẦU sau khi mạng đã bị cắt. nil: không có lệnh nào kịp."
  [history]
  (let [cuts   (->> history
                    (filter #(and (= :start-partition (:f %)) (coll? (:value %))))
                    (map :time))
        writes (->> history
                    (filter #(and (= :write (:f %)) (= :ok (:type %))))
                    (mapv (fn [op] [(:time (h/invocation history op)) (:time op)])))]
    (mapv (fn [cut]
            (when-let [ends (seq (keep (fn [[start end]] (when (> start cut) end)) writes))]
              (long (/ (- (apply min ends) cut) 1e6))))
          cuts)))

(defn recovery-checker
  "Chỉ đo, không kết luận đúng sai."
  []
  (reify checker/Checker
    (check [_ _ history _] {:valid? true :recovery-ms (recoveries history)})))

(defn enough-checker
  "Quá ít thao tác thì đạt cũng vô nghĩa, nên trả :unknown thay vì true."
  [min-ops]
  (reify checker/Checker
    (check [_ _ history _]
      (let [n (count (filter #(and (= :ok (:type %)) (not= :nemesis (:process %))) history))]
        {:valid? (if (< n min-ops) :unknown true) :ok-ops n :min-ops min-ops}))))

(defn workload [ops-per-key]
  {:client    (->RegisterClient nil)
   :generator (generator ops-per-key)
   :checker   (checker/compose
                {:recovery (recovery-checker)
                 :keys     (independent/checker
                             (checker/compose
                               {:linear   (checker/linearizable
                                            {:model (model/cas-register :missing)})
                                :timeline (timeline/html)}))})})
