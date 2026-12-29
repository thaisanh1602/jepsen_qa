(ns jepsen.etcdlab.txn-test
  "Test client của bài set, append và bank bằng etcd giả."
  (:require [clojure.test :refer [deftest is testing]]
            [jepsen [checker :as checker] [history :as h]]
            [jepsen.etcdlab [append :as append] [bank :as bank] [client :as c]
                            [fake-etcd :refer [with-etcd]] [set :as set]]))

(deftest bai-set
  (with-etcd base
    (is (= [] (set/read-all! base)))
    (doseq [x [2 0 10]] (set/add! base x))
    (is (= [0 2 10] (set/read-all! base)))))

(deftest bai-append
  (with-etcd base
    (is (= [[:r 1 []] [:append 1 5] [:r 1 [5]]]
           (append/run-txn! base [[:r 1 nil] [:append 1 5] [:r 1 nil]] true)))
    (is (= [[:append 1 6] [:append 2 7] [:r 1 [5 6]]]
           (append/run-txn! base [[:append 1 6] [:append 2 7] [:r 1 nil]] true)))
    (is (= [[:r 1 [5 6]] [:r 2 [7]]]
           (append/run-txn! base [[:r 1 nil] [:r 2 nil]] true)))))

(deftest co-nguoi-vua-sua
  (with-etcd base
    (let [cu (c/snapshot! base ["a"])]
      (is (true? (c/commit! base cu {"a" 1} true)))
      (testing "dùng lại bản đọc cũ thì bị từ chối"
        (is (false? (c/commit! base cu {"a" 2} true)))
        (is (= 1 (get-in (c/snapshot! base ["a"]) ["a" :value]))))
      (testing "bỏ điều kiện so sánh thì ghi đè mất dữ liệu"
        (is (true? (c/commit! base cu {"a" 2} false)))))))

(deftest bai-bank
  (with-etcd base
    (bank/open-accounts! base [0 1 2] 100)
    (bank/open-accounts! base [0 1 2] 100)                  ; gọi lại không đổi gì
    (is (= {0 34 1 33 2 33} (bank/balances! base [0 1 2])))
    (is (= :ok (bank/transfer! base {:from 0 :to 1 :amount 4} true)))
    (is (= :not-enough (bank/transfer! base {:from 0 :to 1 :amount 99} true)))
    (is (= {0 30 1 37 2 33} (bank/balances! base [0 1 2])))))

(deftest hong-o-buoc-doc-thi-chac-chan-chua-ghi
  (let [op (c/guard {:f :txn} :txn #(c/definite (fn [] (throw (ex-info "hết giờ" {})))))]
    (is (= :fail (:type op))))
  (is (= :info (:type (c/guard {:f :txn} :txn #(throw (ex-info "hết giờ" {})))))))

(defn check-set [& rows]
  (checker/check (checker/set-full {:linearizable? true}) {}
                 (h/history (map-indexed (fn [i [p t f v]] {:time (* i 1000000) :process p :type t :f f :value v})
                                         rows)) {}))

(deftest set-ket-qua-khong-ro
  (testing "SET-04: không rõ đã thêm chưa thì có hay không đều được"
    (doseq [cuoi [[1] [1 2]]]
      (is (true? (:valid? (check-set [0 :invoke :add 1] [0 :ok :add 1]
                                     [1 :invoke :add 2] [1 :info :add 2]
                                     [2 :invoke :read nil] [2 :ok :read cuoi]))))))
  (testing "đã báo xong mà mất thì sai"
    (is (= [2] (:lost (check-set [0 :invoke :add 1] [0 :ok :add 1]
                                 [1 :invoke :add 2] [1 :ok :add 2]
                                 [2 :invoke :read nil] [2 :ok :read [1]]))))))
