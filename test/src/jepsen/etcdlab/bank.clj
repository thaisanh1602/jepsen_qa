(ns jepsen.etcdlab.bank
  "Bài chuyển tiền: tiền chạy qua lại giữa các tài khoản, tổng không bao giờ đổi."
  (:require [jepsen [client :as client] [generator :as gen]]
            [jepsen.etcdlab.client :as c]
            [jepsen.tests.bank :as bank]))

(defn path [account] (str "bank/" account))

(defn balances!
  "Số dư của mọi tài khoản tại cùng một thời điểm."
  [base accounts]
  (let [snap (c/snapshot! base (map path accounts))]
    (into {} (for [a accounts] [a (:value (snap (path a)))]))))

(defn open-accounts!
  "Mở tài khoản nếu chưa có. Nhiều khách cùng gọi thì chỉ một người thành công."
  [base accounts total]
  (let [snap (c/snapshot! base (map path accounts))]
    (when (every? #(= "0" (:rev %)) (vals snap))
      (let [each  (quot total (count accounts))
            extra (- total (* each (count accounts)))]
        (c/commit! base snap
                   (map-indexed (fn [i a] [(path a) (if (zero? i) (+ each extra) each)]) accounts)
                   true)))))

(defn transfer!
  "Trả về :ok, :conflict nếu có người vừa sửa, hoặc :not-enough nếu không đủ tiền."
  [base {:keys [from to amount]} check?]
  (let [snap  (c/definite #(c/snapshot! base [(path from) (path to)]))
        from' (- (:value (snap (path from))) amount)
        to'   (+ (:value (snap (path to))) amount)]
    (cond (neg? from')                                          :not-enough
          (c/commit! base snap {(path from) from' (path to) to'} check?) :ok
          :else                                                 :conflict)))

(defrecord BankClient [base]
  client/Client
  (open!   [this _ node] (assoc this :base (c/url node 2379)))
  (setup!  [_ test] (open-accounts! base (:accounts test) (:total-amount test)))
  (invoke! [_ test {:keys [f value] :as op}]
    (c/guard op f
      #(case f
         :read     (assoc op :type :ok :value (balances! base (:accounts test)))
         :transfer (let [r (transfer! base value (not= :no-compare (:bug test)))]
                     (if (= :ok r) (assoc op :type :ok) (assoc op :type :fail :error r))))))
  (teardown! [_ _])
  (close!    [_ _]))

(defn workload []
  (let [b (bank/test)]
    {:client    (->BankClient nil)
     :generator (gen/stagger 1/40 (:generator b))
     :checker   (:checker b)
     :test      (select-keys b [:accounts :total-amount :max-transfer])}))
