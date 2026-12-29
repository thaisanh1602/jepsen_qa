(ns jepsen.etcdlab.set
  "Bài set: thêm nhiều phần tử, phần tử nào đã báo xong thì không được mất."
  (:require [jepsen [checker :as checker] [client :as client] [generator :as gen]]
            [jepsen.etcdlab.client :as c]))

;; Mỗi phần tử là một khóa riêng: set/0, set/1, ...
(defn add! [base x] (c/call! base "kv/put" {:key (c/b64 (str "set/" x)) :value (c/b64 x)}))

(defn read-all!
  "Đọc mọi khóa bắt đầu bằng set/. Dấu \"0\" đứng ngay sau \"/\" trong bảng mã."
  [base]
  (->> (c/call! base "kv/range" {:key (c/b64 "set/") :range_end (c/b64 "set0")})
       :kvs (mapv (comp c/unb64 :value)) sort vec))

(defrecord SetClient [base]
  client/Client
  (open!   [this _ node] (assoc this :base (c/url node 2379)))
  (setup!  [_ _])
  (invoke! [_ test {:keys [f value] :as op}]
    (c/guard op f
      #(case f
         :add  (do (when-not (and (= :drop-adds (:bug test)) (= 7 (mod value 50)))
                     (add! base value))
                   (assoc op :type :ok))
         :read (assoc op :type :ok :value (read-all! base)))))
  (teardown! [_ _])
  (close!    [_ _]))

(defn workload []
  {:client          (->SetClient nil)
   :generator       (->> (gen/reserve 5 (map (fn [x] {:f :add :value x}) (range))
                                      (repeat {:f :read}))
                         (gen/stagger 1/20))
   ;; Mỗi luồng đọc cho đến khi được một lần
   :final-generator (gen/each-thread (gen/until-ok (repeat {:f :read})))
   :checker         (checker/set-full {:linearizable? true})})
