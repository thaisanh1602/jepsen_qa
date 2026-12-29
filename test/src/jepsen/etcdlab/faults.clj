(ns jepsen.etcdlab.faults
  "Phần 5 - Nemesis: gây lỗi, và đo xem lỗi có THẬT SỰ xảy ra không."
  (:require [clojure.string :as str]
            [jepsen [checker :as checker] [control :as c] [nemesis :as n]]
            [jepsen.etcdlab.ops :as ops]
            [jepsen.nemesis.combined :as nc]))

;; ---------- Đo bằng chứng ----------
(defn blocked-from
  "Chạy trên một node: những node nào nó không kết nối được? Dùng cổng SSH vì cổng
  này luôn mở, kể cả khi etcd đã chết. Nhờ vậy chỉ mạng bị cắt mới bị tính."
  [others]
  (let [cmd (str "for n in " (str/join " " others) "; do "
                 "(nc -z -w 1 $n 22 || echo $n) & done; wait")]
    (set (remove str/blank? (str/split-lines (c/exec :bash :-c cmd))))))

(defn etcd-state
  "S, R...: đang chạy. T: bị treo. none: không có tiến trình."
  []
  (let [s (c/exec :bash :-c "ps -o stat= -C etcd | cut -c1 | head -1")]
    (if (str/blank? s) "none" (str/trim s))))

(defn measure
  "Đo trạng thái thật của cả cụm: node -> {:blocked #{...} :etcd \"S\"}"
  [test]
  (c/on-nodes test (fn [test node]
                     {:blocked (blocked-from (remove #{node} (:nodes test)))
                      :etcd    (etcd-state)})))

(defrecord Evidence [nemesis]
  n/Reflection
  (fs [_] (n/fs nemesis))
  n/Nemesis
  (setup!    [_ test] (->Evidence (n/setup! nemesis test)))
  (invoke!   [_ test op] (let [op' (n/invoke! nemesis test op)]
                           (assoc op' :evidence (measure test))))
  (teardown! [_ test] (n/teardown! nemesis test)))

;; ---------- So lời nói với bằng chứng ----------
(defn mismatch
  "op là lời nemesis nói. Trả về mô tả nếu bằng chứng không khớp, nil nếu khớp."
  [{:keys [f value evidence]}]
  (let [cut    (set (for [[a {:keys [blocked]}] evidence, b blocked] #{a b}))
        states (fn [bad?] (seq (for [[node _] value
                                     :let [s (get-in evidence [node :etcd])]
                                     :when (bad? s)] [node s])))]
    (case f
      :start-partition (let [said (set (for [[a bs] (second value), b bs] #{a b}))]
                         (when (or (empty? said) (not= said cut))
                           {:said-cut said :really-cut cut}))
      :stop-partition  (when (seq cut) {:still-cut cut})
      :kill            (when-let [s (states #(not= "none" %))] {:not-killed s})
      :pause           (when-let [s (states #(not (#{"T" "none"} %)))] {:not-paused s})
      :resume          (when-let [s (states #(= "T" %))] {:still-paused s})
      :start           (when-let [s (states #(= "none" %))] {:not-started s})
      :compact         (when-not (or (:skipped value) (= :compacted (:proof value))) value)
      :remove-member   (when-not (or (:skipped value) (not-any? #{(:node value)} (:members value))) value)
      :add-member      (when-not (or (:skipped value) (and (:serving value) (some #{(:node value)} (:members value)))) value)
      nil)))

(defn evidence-checker
  "Lỗi nào cũng phải có bằng chứng. Yêu cầu gây lỗi mà không có lỗi nào: không kết luận."
  [faults]
  (reify checker/Checker
    (check [_ _ history _]
      (let [ops  (filter :evidence history)
            bad  (keep #(when-let [m (mismatch %)] (assoc m :f (:f %))) ops)
            real (count (filter #(and (#{:start-partition :kill :pause :compact :remove-member} (:f %))
                                      (not (:skipped (:value %)))) ops))]
        {:valid?       (cond (seq bad)                            false
                             (and (seq faults) (zero? real)) :unknown
                             :else                                true)
         :faults-count real
         :mismatches   (vec (take 5 bad))}))))

;; ---------- Chọn lỗi ----------
(defn package
  "faults: tập con của #{:partition :leader :kill :kill-all :pause :stall}.
  :leader là cắt mạng nhắm vào trưởng nhóm. :stall là treo quá nửa số node.
  :kill-all là giết cả 5 node cùng lúc.
  :compact là nén lịch sử, :member là bớt rồi thêm node.
  wrap: hàm bọc quanh nemesis, dùng để cài lỗi giả (xem bugs.clj)."
  [db faults wrap]
  (let [leader? (contains? faults :leader)
        stall?  (contains? faults :stall)
        all?    (contains? faults :kill-all)
        ;; Jepsen lấy mục tiêu của cả kill và pause từ :kill
        targets (cond stall? [:majority] all? [:all] :else [:one :minority])
        opts {:db        db
              :interval  5
              :faults    (cond-> faults leader? (conj :partition) stall? (conj :pause)
                           all? (conj :kill))
              :partition {:targets (if leader? [:primaries]
                                       [:one :majority :majorities-ring])}
              :kill      {:targets targets}
              :pause     {:targets targets}}
        pkg  (nc/compose-packages [(nc/partition-package opts) (nc/db-package opts)
                                   (ops/package faults 5)])]
    (update pkg :nemesis #(->Evidence (wrap %)))))
