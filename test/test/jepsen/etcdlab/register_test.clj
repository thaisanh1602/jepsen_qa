(ns jepsen.etcdlab.register-test
  "Test checker bằng lịch sử tự viết, đã biết trước đáp án."
  (:require [clojure.test :refer [deftest is]]
            [jepsen [checker :as checker] [history :as h]]
            [jepsen.etcdlab.register :as reg]
            [knossos.model :as model]))

(defn hist [& rows]
  (h/history (map (fn [[ms p t f v]]
                    {:time (long (* ms 1e6)) :process p :type t :f f :value v}) rows)))

(deftest do-thoi-gian-phuc-hoi
  (is (= [1500 nil]
         (reg/recoveries
           (hist [0    0 :invoke :write 1]
                 [100  :nemesis :info :start-partition :primaries]
                 [200  :nemesis :info :start-partition [:isolated {}]]
                 [300  0 :ok :write 1]          ; bắt đầu trước khi cắt: không tính
                 [400  1 :invoke :write 2]
                 [1700 1 :ok :write 2]          ; 1700 - 200 = 1500
                 [2000 :nemesis :info :start-partition [:isolated {}]])))))

(deftest mat-du-lieu-phai-bi-phat-hien
  (let [check #(:valid? (checker/check
                          (checker/linearizable {:model (model/cas-register :missing)})
                          {:name "unit" :start-time (java.time.ZonedDateTime/now)} % {}))]
    (is (true? (check (hist [0 0 :invoke :write 1] [1 0 :ok :write 1]
                            [2 1 :invoke :read nil] [3 1 :ok :read 1]))))
    (is (false? (check (hist [0 0 :invoke :write 1] [1 0 :ok :write 1]
                             [2 1 :invoke :read nil] [3 1 :ok :read :missing]))))))
