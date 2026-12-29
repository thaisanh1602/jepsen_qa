;; Tổng hợp mọi kết quả trong store/ thành bảng Markdown.
;;   docker compose exec -T control lein run -m clojure.main bao-cao.clj 2026-12-29T05:00
;; Tham số: chỉ tính các lần chạy bắt đầu từ thời điểm này (giờ UTC, như tên thư mục).
(require '[clojure.edn :as edn] '[clojure.java.io :as io] '[clojure.string :as str])

(def since (or (first *command-line-args*) ""))

(defn read-results [dir]
  (let [f (io/file dir "results.edn")]
    (when (.exists f)
      (edn/read-string {:default (fn [_ v] v)} (slurp f)))))

(def runs
  (for [test-dir (sort (.listFiles (io/file "store")))
        :when (and (.isDirectory test-dir) (not (#{"latest" "current" "unit"} (.getName test-dir))))
        run-dir (sort (.listFiles test-dir))
        :let [t (.getName run-dir)]
        :when (and (re-find #"^\d{4}-" t) (<= 0 (compare t since)))]
    {:name (.getName test-dir) :time t :results (read-results run-dir)}))

(defn total [k rs] (reduce + (map #(get-in % [:results :stats k] 0) rs)))
(defn median [xs] (nth (vec (sort xs)) (quot (count xs) 2)))

(println "| Bài | Số lần | Đúng | Có lỗi | Không kết luận | Hỏng | `:ok` | `:fail` | `:info` | Lần gây lỗi | Phục hồi, ms (giữa / lâu nhất) |")
(println "|---|---|---|---|---|---|---|---|---|---|---|")
(doseq [[name rs] (group-by :name runs)]
  (let [verdict (frequencies (map #(get-in % [:results :valid?] :crashed) rs))
        rec     (remove nil? (mapcat #(get-in % [:results :workload :recovery :recovery-ms]) rs))]
    (println (str "| " (str/join " | "
      [name (count rs) (verdict true 0) (verdict false 0) (verdict :unknown 0) (verdict :crashed 0)
       (total :ok-count rs) (total :fail-count rs) (total :info-count rs)
       (reduce + (map #(get-in % [:results :faults :faults-count] 0) rs))
       (if (seq rec) (str (median rec) " / " (apply max rec)) "–")]) " |"))))
