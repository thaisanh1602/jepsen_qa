(ns jepsen.etcdlab.watch
  "Bài watch: nhiều người cùng theo dõi thay đổi. Ai cũng phải nhận đủ mọi sự kiện,
  đúng thứ tự, không trùng, kể cả khi liên tục ngắt rồi nối lại."
  (:require [cheshire.core :as json]
            [clojure.java.io :as io]
            [clojure.set :as set]
            [jepsen [checker :as checker] [client :as client] [generator :as gen]]
            [jepsen.etcdlab.client :as c])
  (:import (java.io IOException InputStream)
           (java.net URI)
           (java.net.http HttpClient HttpClient$Version HttpRequest
                          HttpRequest$BodyPublishers HttpResponse$BodyHandlers)
           (java.time Duration)))

(def prefix {:key (c/b64 "watch/") :range_end (c/b64 "watch0")})
(defonce http (-> (HttpClient/newBuilder) (.version HttpClient$Version/HTTP_1_1)
                  (.connectTimeout (Duration/ofSeconds 2)) .build))

(defn parse-events
  "Một dòng JSON từ etcd -> các sự kiện [revision giá-trị]."
  [line]
  (for [{:keys [kv]} (get-in (json/parse-string line true) [:result :events])]
    [(parse-long (:mod_revision kv)) (c/unb64 (:value kv))]))

(defn watch!
  "Theo dõi từ revision from, trong ms mili giây hoặc tới khi gặp revision until."
  [base from ms until]
  (let [req    (-> (HttpRequest/newBuilder (URI/create (str base "/v3/watch")))
                   (.timeout (Duration/ofSeconds 3))
                   (.POST (HttpRequest$BodyPublishers/ofString
                            (json/generate-string
                              {:create_request (assoc prefix :start_revision (str from))})))
                   .build)
        body   ^InputStream (.body (.send ^HttpClient http req (HttpResponse$BodyHandlers/ofInputStream)))
        closer (future (Thread/sleep (long ms)) (.close body))
        reader (io/reader body)]
    (try
      (loop [events []]
        ;; Mất kết nối hoặc hết giờ giữa chừng: giữ những gì đã nhận trọn vẹn
        (let [line   (try (.readLine ^java.io.BufferedReader reader) (catch IOException _ nil))
              more   (when line (try (parse-events line) (catch com.fasterxml.jackson.core.JacksonException _ nil)))
              events (into events more)]
          (if (or (nil? line) (nil? more) (and until (>= (or (first (peek events)) 0) until)))
            events
            (recur events))))
      (finally (future-cancel closer) (.close body)))))

(defn last-revision
  "Revision của lần ghi cuối cùng, hỏi bằng đọc chuẩn."
  [base]
  (reduce max 0 (map (comp parse-long :mod_revision) (:kvs (c/call! base "kv/range" prefix)))))

(defn resume!
  "Theo dõi tiếp từ chỗ đã dừng. next là atom giữ revision kế tiếp cần nhận."
  [base next ms until skip?]
  (let [events (watch! base (if skip? (inc @next) @next) ms until)]
    (when-let [[rev _] (peek events)] (reset! next (inc rev)))
    events))

(defrecord WatchClient [base next]
  client/Client
  (open!   [this _ node] (assoc this :base (c/url node 2379) :next (atom 1)))
  (setup!  [_ _])
  (invoke! [_ test {:keys [f value] :as op}]
    (let [skip? (= :skip-event (:bug test))]
      (c/guard op (if (= f :write) :write :read)
        #(case f
           :write (let [r (c/call! base "kv/put" {:key   (c/b64 (str "watch/" (mod value 3)))
                                                  :value (c/b64 value)})]
                    (assoc op :type :ok :rev (parse-long (get-in r [:header :revision]))))
           :watch (assoc op :type :ok :value (resume! base next 1000 nil skip?))
           ;; Cuối bài: nhận cho đến khi đuổi kịp lần ghi cuối cùng
           :catch-up
           (let [target   (last-revision base)
                 deadline (+ (System/currentTimeMillis) 20000)]
             (loop [events []]
               (cond (> @next target) (assoc op :type :ok :value events)
                     (> (System/currentTimeMillis) deadline)
                     (assoc op :type :ok :value events :behind true)
                     :else (recur (into events (resume! base next 3000 target skip?))))))))))
  (teardown! [_ _])
  (close!    [_ _]))

;; ---------- Checker ----------
(defn watcher-problems
  "Người chưa đuổi kịp (finished? = false) chỉ bị tính là sót những sự kiện nằm TRƯỚC
  sự kiện cuối cùng họ đã nhận. Phần sau đó có thể chỉ là chưa tới."
  [expected events finished?]
  (let [revs  (map first events)
        due?  #(or finished? (< (first %) (reduce max 0 revs)))]
    {:missing   (vec (take 5 (sort (filter due? (set/difference expected (set events))))))
     :unordered (vec (take 5 (keep (fn [[a b]] (when (>= a b) [a b])) (partition 2 1 revs))))}))

(defn watch-checker []
  (reify checker/Checker
    (check [_ _ history _]
      (let [oks      (filter #(= :ok (:type %)) history)
            watched  (filter #(#{:watch :catch-up} (:f %)) oks)
            logs     (into {} (for [[p ops] (group-by :process watched)] [p (vec (mapcat :value ops))]))
            written  (set (for [op oks :when (= :write (:f op))] [(:rev op) (:value op)]))
            ;; Mọi thứ đã ghi xong, cộng những gì ít nhất một người đã thấy
            expected (into written (mapcat val logs))
            finished (set (map :process (filter #(and (= :catch-up (:f %)) (not (:behind %))) oks)))
            bad      (into {} (for [[p events] logs
                                    :let [r (watcher-problems expected events (contains? finished p))]
                                    :when (some seq (vals r))] [p r]))]
        {:valid?   (cond (seq bad) false
                         (or (empty? logs) (not= finished (set (keys logs)))) :unknown
                         :else true)
         :watchers (count logs) :events (count expected) :writes (count written) :problems bad}))))

(defn workload []
  {:client          (->WatchClient nil nil)
   :generator       (->> (gen/reserve 5 (map (fn [x] {:f :write :value x}) (range))
                                      (repeat {:f :watch}))
                         (gen/stagger 1/20))
   :final-generator (gen/reserve 5 nil (gen/each-thread (gen/until-ok (repeat {:f :catch-up}))))
   :checker         (watch-checker)})
