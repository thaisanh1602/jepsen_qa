(ns jepsen.etcdlab.faults-test
  "Test phần so lời nói của nemesis với bằng chứng, không cần cụm thật."
  (:require [clojure.test :refer [deftest is testing]]
            [jepsen [checker :as checker] [history :as h]]
            [jepsen.etcdlab [bugs :as bugs] [faults :as faults] [register :as register]]))

(defn node [blocked etcd] {:blocked blocked :etcd etcd})
(def healthy {"n1" (node #{} "S") "n2" (node #{} "S") "n3" (node #{} "S")})
(def n1-cut  {"n1" (node #{"n2" "n3"} "S") "n2" (node #{"n1"} "S") "n3" (node #{"n1"} "S")})
(def cut-op  {:f :start-partition
              :value [:isolated {"n1" #{"n2" "n3"} "n2" #{"n1"} "n3" #{"n1"}}]})

(deftest cat-mang
  (is (nil? (faults/mismatch (assoc cut-op :evidence n1-cut))))
  (is (some? (faults/mismatch (assoc cut-op :evidence healthy))) "nói cắt mà mạng vẫn thông")
  (is (some? (faults/mismatch (assoc cut-op :evidence (assoc-in n1-cut ["n2" :blocked] #{"n1" "n3"}))))
      "cắt nhiều hơn đã nói")
  (is (nil? (faults/mismatch {:f :stop-partition :value :network-healed :evidence healthy})))
  (is (some? (faults/mismatch {:f :stop-partition :value :network-healed :evidence n1-cut}))))

(deftest tien-trinh
  (let [ev (assoc healthy "n1" (node #{} "none") "n2" (node #{} "T"))]
    (is (nil?  (faults/mismatch {:f :kill :value {"n1" ""} :evidence ev})))
    (is (some? (faults/mismatch {:f :kill :value {"n3" ""} :evidence ev})))
    (is (nil?  (faults/mismatch {:f :pause :value {"n2" ""} :evidence ev})))
    (is (some? (faults/mismatch {:f :pause :value {"n3" ""} :evidence ev})))
    (is (some? (faults/mismatch {:f :resume :value {"n2" ""} :evidence ev})))))

(defn check [c & ops]
  (:valid? (checker/check c {} (h/history (map-indexed #(assoc %2 :time %1) ops)) {})))

(deftest ket-luan
  (let [nem {:process :nemesis :type :info}
        c   (faults/evidence-checker #{:partition})]
    (is (true?  (check c (merge nem cut-op {:evidence n1-cut}))))
    (is (false? (check c (merge nem cut-op {:evidence healthy}))))
    (testing "yêu cầu gây lỗi mà không có lỗi nào thì không kết luận"
      (is (= :unknown (check c (assoc nem :f :other)))))
    (is (true? (check (faults/evidence-checker #{}) (assoc nem :f :other))))))

(deftest it-thao-tac
  (let [ops (for [i (range 4)] {:process 0 :type (if (even? i) :invoke :ok) :f :read :value 1})]
    (is (true? (apply check (register/enough-checker 2) ops)))
    (is (= :unknown (apply check (register/enough-checker 3) ops)))))

(deftest cai-loi
  (is (= :ok   (:type (bugs/mislabel {:type :info} :ok))))
  (is (= :fail (:type (bugs/mislabel {:type :fail} :ok))) "không đụng tới kết quả đã rõ"))
