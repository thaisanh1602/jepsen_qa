(ns jepsen.etcdlab.ops
  "Việc vận hành khi đang có tải: bớt và thêm node, nén lịch sử."
  (:require [clojure.string :as str]
            [jepsen [control :as c] [generator :as gen] [nemesis :as n]]
            [jepsen.etcdlab [client :as client] [db :as db]]))

(defn try-nodes
  "Gọi f với địa chỉ từng node cho đến khi có node trả lời."
  [test f]
  (loop [[node & more] (shuffle (:nodes test)), err nil]
    (if node
      (let [r (try [(f (client/url node 2379))] (catch Exception e e))]
        (if (vector? r) (first r) (recur more r)))
      (throw err))))

(defn members
  "Tên node -> ID, tính cả node đã được thêm nhưng chưa khởi động xong. Node như vậy
  chưa có tên, nên phải lấy tên từ địa chỉ của nó."
  [test]
  (into {} (for [{:keys [peerURLs ID]} (:members (try-nodes test #(client/call! % "cluster/member/list" {})))]
             [(.getHost (java.net.URI. (first peerURLs))) ID])))

(defn await-serving!
  "Chờ node trả lời được, tối đa 10 giây."
  [node]
  (loop [tries 40]
    (let [ok (try (client/call! (client/url node 2379) "kv/range" {:key (client/b64 "x")}) true
                  (catch Exception _ false))]
      (if (or ok (zero? tries)) ok (do (Thread/sleep 250) (recur (dec tries)))))))

;; ---------- Nén lịch sử ----------
(defn compact!
  "Xóa mọi phiên bản cũ. Bằng chứng: đọc lại phiên bản cũ phải bị từ chối."
  [test]
  (let [req {:key (client/b64 "x")}
        rev (parse-long (get-in (try-nodes test #(client/call! % "kv/range" req)) [:header :revision]))]
    ;; Revision 1 là cụm chưa ghi gì; đọc revision 0 lại có nghĩa là "bản mới nhất"
    (if (< rev 3)
      {:skipped :nothing-to-compact}
      (do (try-nodes test #(client/call! % "kv/compaction" {:revision (str rev) :physical true}))
          {:revision rev
           :proof (try (try-nodes test #(client/call! % "kv/range" (assoc req :revision (str (dec rev)))))
                       :old-revision-still-readable
                       (catch Exception e
                         (if (str/includes? (str (ex-message e)) "compacted")
                           :compacted
                           (ex-message e))))}))))

;; ---------- Bớt và thêm node ----------
(defn wait-members [test n]
  (loop [tries 20]
    (let [m (members test)]
      (if (or (= n (count m)) (zero? tries)) (vec (sort (keys m)))
        (do (Thread/sleep 250) (recur (dec tries)))))))

(defn remove-member! [test node]
  (let [ms (members test)]
    (try-nodes test #(client/call! % "cluster/member/remove" {:ID (ms node)}))
    (c/on-nodes test [node] (fn [_ _] (db/signal! :KILL) (Thread/sleep 300) (c/exec :rm :-rf db/data)))
    {:node node :members (wait-members test (dec (count ms)))}))

(defn add-member! [test node]
  (let [ms (members test)]
    (try-nodes test #(client/call! % "cluster/member/add" {:peerURLs [(client/url node 2380)]}))
    (c/on-nodes test [node] (fn [test node] (db/start-etcd! test node (conj (vec (keys ms)) node) :existing)))
    {:node node :members (wait-members test (inc (count ms))) :serving (await-serving! node)}))

(defrecord OpsNemesis [out]                 ; out: node đang bị loại, hoặc nil
  n/Reflection
  (fs [_] #{:compact :remove-member :add-member})
  n/Nemesis
  (setup!    [this _] this)
  (invoke!   [_ test {:keys [f] :as op}]
    (assoc op :value
      (try
        (case f
          :compact       (compact! test)
          :remove-member (if @out {:skipped :already-removed}
                           (let [node (rand-nth (:nodes test)) r (remove-member! test node)]
                             (reset! out node) r))
          :add-member    (if-let [node @out]
                           (let [r (add-member! test node)] (reset! out nil) r)
                           {:skipped :nothing-to-add}))
        ;; etcd từ chối (ví dụ đang bầu trưởng nhóm): không phải bug, lượt sau làm lại
        (catch Exception e {:skipped (or (ex-message e) (str (class e)))}))))
  (teardown! [_ _]))

(defn package [faults interval]
  (let [compact {:type :info :f :compact}
        remove  {:type :info :f :remove-member}
        add     {:type :info :f :add-member}
        gens    (cond-> []
                  (faults :compact) (conj (gen/repeat compact))
                  (faults :member)  (conj (gen/flip-flop (gen/repeat remove) (gen/repeat add))))]
    {:nemesis         (->OpsNemesis (atom nil))
     :generator       (when (seq gens) (gen/stagger interval (gen/mix gens)))
     :final-generator (when (faults :member) add)
     :perf            #{{:name "member" :start #{:remove-member} :stop #{:add-member} :color "#A0E9A9"}
                        {:name "compact" :fs #{:compact} :color "#C9A0E9"}}}))
