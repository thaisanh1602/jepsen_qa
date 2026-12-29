(ns jepsen.etcdlab.fake-etcd
  "etcd giả chạy trong bộ nhớ: đủ range, put, txn để test client mà không cần cụm."
  (:require [cheshire.core :as json]
            [org.httpkit.server :as server]))

(defn kvs [{:keys [data]} {:keys [key range_end]}]
  (for [[k [v rev]] (sort data)
        :when (if range_end (and (<= 0 (compare k key)) (neg? (compare k range_end))) (= k key))]
    {:key k :value v :mod_revision (str rev)}))

(defn holds? [{:keys [data]} {:keys [key target value mod_revision]}]
  (let [[v rev] (data key)]
    (case target "VALUE" (= v value) "MOD" (= (str (or rev 0)) mod_revision))))

(defn txn [state {:keys [compare success]}]
  (if-not (every? #(holds? state %) compare)
    [state {}]
    (let [rev    (inc (:rev state))
          puts   (keep :request_put success)
          state' (if (empty? puts) state
                   (reduce (fn [s {:keys [key value]}] (assoc-in s [:data key] [value rev]))
                           (assoc state :rev rev) puts))]
      [state' {:succeeded true
               :responses (for [{r :request_range} success]
                            (if r {:response_range {:kvs (kvs state r)}} {:response_put {}}))}])))

(defn handler [state]
  (fn [{:keys [uri body]}]
    (let [req (json/parse-string (slurp body) true)
          out (locking state
                (let [[s r] (case uri
                              "/v3/kv/range" [@state {:kvs (kvs @state req)}]
                              "/v3/kv/put"   (txn @state {:success [{:request_put req}]})
                              "/v3/kv/txn"   (txn @state req))]
                  (reset! state s) r))]
      {:status 200 :body (json/generate-string out)})))

(defmacro with-etcd
  "Chạy body với base là địa chỉ của một etcd giả mới."
  [base & body]
  `(let [s# (server/run-server (handler (atom {:rev 1 :data {}}))
                               {:port 0 :ip "127.0.0.1" :legacy-return-value? false})
         ~base (str "http://127.0.0.1:" (server/server-port s#))]
     (try ~@body (finally (server/server-stop! s# {:timeout 0})))))
