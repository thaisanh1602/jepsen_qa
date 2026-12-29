(ns jepsen.etcdlab.lock
  "Bài khóa: chỉ người giữ khóa mới được sửa một tài nguyên chung.
  Mỗi lần sửa gồm: giành khóa, đọc danh sách, làm việc, ghi lại danh sách có thêm phần tử.
  Hai người cùng vào một lúc thì người ghi sau đè mất phần tử của người ghi trước."
  (:require [jepsen [checker :as checker] [client :as client] [generator :as gen]]
            [jepsen.etcdlab.client :as c]))

(def ttl-s 2)               ; khóa tự hết hạn sau 2 giây nếu không gia hạn
(def work-ms 50)            ; bình thường làm việc rất nhanh
(def pause-ms 5000)         ; khách bị đứng hình: lâu hơn hẳn thời hạn khóa

;; ---------- Khóa của etcd ----------
(defn lock!
  "Giành khóa. Trả về {:lease :token}. Token là revision lúc tạo khóa: ai giành khóa
  sau thì có số lớn hơn."
  [base]
  (binding [c/*timeout-ms* 10000]
    (let [lease (:ID (c/call! base "lease/grant" {:TTL ttl-s}))
          key   (:key (c/call! base "lock/lock" {:name (c/b64 "khoa") :lease lease}))
          kv    (first (:kvs (c/call! base "kv/range" {:key key})))]
      (when-not kv (throw (ex-info "khóa hết hạn trước khi kịp dùng" {})))
      {:lease lease :token (parse-long (:create_revision kv))})))

(defn unlock! [base {:keys [lease]}]
  (try (c/call! base "lease/revoke" {:ID lease}) (catch Exception _)))

;; ---------- Tài nguyên chung, nằm ngoài etcd ----------
(defn new-resource [] (atom {:items [] :token 0}))

(defn access!
  "Vào tài nguyên với token. Có fencing thì từ chối token cũ hơn token lớn nhất đã thấy.
  f nhận danh sách hiện tại và trả danh sách mới. Trả nil nếu bị từ chối."
  [resource token fencing? f]
  (locking resource
    (when-not (and fencing? (< token (:token @resource)))
      (:items (swap! resource (fn [r] {:items (f (:items r)) :token (max token (:token r))}))))))

(defn add-item!
  "Đọc, làm việc, rồi ghi đè. Trả về true nếu ghi được."
  [resource token fencing? x sleep-ms]
  (boolean
    (when-let [seen (access! resource token fencing? identity)]
      (Thread/sleep (long sleep-ms))
      (access! resource token fencing? (constantly (conj seen x))))))

(defrecord LockClient [base resource]
  client/Client
  (open!   [this _ node] (assoc this :base (c/url node 2379)))
  (setup!  [_ _])
  (invoke! [_ test {:keys [f value] :as op}]
    (case f
      :read (assoc op :type :ok :value (:items @resource))
      :add  (c/guard op :add
              #(let [lock  (c/definite (fn [] (lock! base)))
                     start (System/nanoTime)
                     pause (and (:pause-clients test) (= 4 (mod value 5)))
                     done  (add-item! resource (:token lock) (:fencing test) value
                                      (if pause pause-ms work-ms))
                     end   (System/nanoTime)]
                 (unlock! base lock)
                 (cond-> (assoc op :type (if done :ok :fail)
                                   :held [start end] :paused pause)
                   (not done) (assoc :error :old-token))))))
  (teardown! [_ _])
  (close!    [_ _]))

;; ---------- Checker ----------
(defn overlaps
  "Có bao nhiêu lần một khách vào khi khách trước còn tưởng mình giữ khóa?"
  [intervals]
  (loop [[[start end] & more] (sort intervals), latest 0, n 0]
    (if start
      (recur more (max latest end) (if (< start latest) (inc n) n))
      n)))

(defn lock-checker []
  (reify checker/Checker
    (check [_ test history _]
      (let [adds   (filter #(= :add (:f %)) history)
            acked  (keep #(when (= :ok (:type %)) (:value %)) adds)
            final  (:value (last (filter #(and (= :read (:f %)) (= :ok (:type %))) history)))
            lost   (sort (remove (set final) acked))
            pauses (count (filter :paused adds))]
        {:valid?     (cond (nil? final)                                       :unknown
                           (seq lost)                                         false
                           (and (:pause-clients test) (zero? pauses)) :unknown
                           :else                                              true)
         :added      (count acked)
         :lost-count (count lost)
         :lost       (vec (take 10 lost))
         :overlaps   (overlaps (keep :held adds))
         :pauses     pauses
         :rejected   (count (filter #(= :old-token (:error %)) adds))}))))

(defn workload []
  {:client          (->LockClient nil (new-resource))
   :generator       (gen/stagger 1/40 (map (fn [x] {:f :add :value x}) (range)))
   :final-generator (gen/once {:f :read})
   :min-ops         30              ; khách đứng hình làm mỗi lượt mất vài giây
   :checker         (lock-checker)})
