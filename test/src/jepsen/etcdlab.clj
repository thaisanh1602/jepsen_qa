(ns jepsen.etcdlab
  "Ghép năm phần thành một bài test và nhận tùy chọn từ dòng lệnh."
  (:require [clojure.string :as str]
            [jepsen [checker :as checker] [cli :as cli]
                    [generator :as gen] [tests :as tests]]
            [jepsen.etcdlab [bugs :as bugs] [append :as append] [bank :as bank]
                            [db :as db] [faults :as faults] [lock :as lock]
                            [register :as register] [set :as set] [watch :as watch]]))

(def workloads
  {:register #(register/workload (:ops-per-key %))
   :set      (fn [_] (set/workload))
   :append   (fn [_] (append/workload))
   :bank     (fn [_] (bank/workload))
   :lock     (fn [_] (lock/workload))
   :watch    (fn [_] (watch/workload))})

(defn etcd-test [opts]
  (let [db       (db/->Etcd)
        bug      (:bug opts)
        nemesis  (faults/package db (:faults opts) #(bugs/wrap-nemesis % bug))
        workload ((workloads (:workload opts)) opts)]
    (merge tests/noop-test (:test workload) opts
      {:name      (str (name (:workload opts)) " "
                       (if (seq (:faults opts))
                         (str/join "," (sort (map name (:faults opts))))
                         "none")
                       (when (:serializable opts) " serializable")
                       (when (:pause-clients opts) " pause-clients")
                       (when (:fencing opts) " fencing")
                       (when bug (str " bug-" (name bug))))
       :db        db
       :client    (bugs/wrap-client (:client workload) bug)
       :nemesis   (:nemesis nemesis)
       :checker   (checker/compose
                    {:perf     (checker/perf {:nemeses (:perf nemesis)})
                     :stats    (checker/stats)     ; mỗi loại thao tác phải có lần thành công
                     :crash    (checker/unhandled-exceptions)
                     :faults   (faults/evidence-checker (:faults opts))
                     :enough   (register/enough-checker (or (:min-ops opts) (:min-ops workload) 200))
                     :workload (:checker workload)})
       :generator (gen/phases
                    (->> (:generator workload)
                         (gen/nemesis (:generator nemesis))
                         (gen/time-limit (:time-limit opts)))
                    ;; Chữa lành cụm, chờ hồi phục, rồi đọc lần cuối (nếu bài cần)
                    (gen/nemesis (:final-generator nemesis))
                    (when-let [final (:final-generator workload)]
                      [(gen/sleep 5) (gen/time-limit 30 (gen/clients final))]))})))

(def all-faults #{:partition :leader :kill :kill-all :pause :stall :compact :member})

(def cli-opts
  [["-w" "--workload NAME" "register, set, append, bank, lock hoặc watch"
    :default :register :parse-fn keyword
    :validate [workloads "Chỉ nhận register, set, append, bank, lock, watch"]]
   [nil "--faults LIST" "none, hoặc các lỗi cách nhau bằng dấu phẩy: partition,leader,kill,kill-all,pause,stall,compact,member"
    :default #{:partition}
    :parse-fn #(set (map keyword (remove #{"none" ""} (str/split % #","))))
    :validate [#(every? all-faults %) "Chỉ nhận none, partition, leader, kill, kill-all, pause, stall, compact, member"]]
   [nil "--serializable" "Đọc tại chỗ: nhanh nhưng có thể cũ" :default false]
   [nil "--pause-clients" "Bài lock: thỉnh thoảng khách đứng hình lâu hơn thời hạn khóa" :default false]
   [nil "--fencing" "Bài lock: tài nguyên từ chối người giữ khóa cũ" :default false]
   [nil "--min-ops NUM" "Ít hơn số thao tác thành công này thì không kết luận. Mặc định tùy bài, thường là 200"
    :parse-fn parse-long :validate [nat-int? "Phải là số không âm"]]
   [nil "--ops-per-key NUM" "Bài register: đổi khóa sau bấy nhiêu thao tác"
    :default 150 :parse-fn parse-long :validate [pos-int? "Phải là số dương"]]
   [nil "--bug NAME" "Cố ý cài lỗi vào bài test: timeout-ok, timeout-fail, fake-faults, drop-adds, no-compare, skip-event"
    :parse-fn keyword
    :validate [bugs/bugs "Không có lỗi cài sẵn tên này"]]])

(defn -main [& args]
  (cli/run! (merge (cli/single-test-cmd {:test-fn etcd-test :opt-spec cli-opts})
                   (cli/serve-cmd))
            args))
