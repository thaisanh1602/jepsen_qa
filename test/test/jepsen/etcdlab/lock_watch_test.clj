(ns jepsen.etcdlab.lock-watch-test
  "Test phần khóa và watch bằng dữ liệu tự viết, không cần cụm thật."
  (:require [clojure.test :refer [deftest is testing]]
            [jepsen [checker :as checker] [history :as h]]
            [jepsen.etcdlab [faults :as faults] [lock :as lock] [watch :as watch]]))

(deftest khoa-cu-de-mat-du-lieu
  (testing "không fencing: khách cũ ghi đè"
    (let [r (lock/new-resource)
          a (future (lock/add-item! r 5 false :a 300))]
      (Thread/sleep 100)
      (is (true? (lock/add-item! r 6 false :b 0)))
      (is (true? @a))
      (is (= [:a] (:items @r)) ":b bị mất")))
  (testing "có fencing: khách cũ bị từ chối"
    (let [r (lock/new-resource)
          a (future (lock/add-item! r 5 true :a 300))]
      (Thread/sleep 100)
      (is (true? (lock/add-item! r 6 true :b 0)))
      (is (false? @a))
      (is (= [:b] (:items @r))))))

(deftest dem-lan-trung
  (is (= 0 (lock/overlaps [[1 2] [3 4] [5 6]])))
  (is (= 2 (lock/overlaps [[1 10] [3 4] [5 6]]))))

(defn check [c test & ops]
  (checker/check c test (h/history (map-indexed #(assoc %2 :time %1 :index %1) ops)) {}))
(defn done [p f v & kvs] (into {:process p :type :ok :f f :value v} (map vec (partition 2 kvs))))

(deftest ket-luan-khoa
  (let [c (lock/lock-checker)]
    (is (true?  (:valid? (check c {} (done 0 :add 1) (done 1 :add 2) (done 0 :read [1 2])))))
    (is (= [2]  (:lost   (check c {} (done 0 :add 1) (done 1 :add 2) (done 0 :read [1])))))
    (is (= :unknown (:valid? (check c {} (done 0 :add 1)))) "chưa đọc lần cuối")))

(deftest ket-luan-watch
  (let [c   (watch/watch-checker)
        w   [(done 0 :write 1 :rev 2) (done 0 :write 2 :rev 3)]
        run (fn [& ops] (:valid? (apply check c {} (concat w ops))))]
    (is (true?  (run (done 5 :watch [[2 1]]) (done 5 :catch-up [[3 2]]) (done 6 :catch-up [[2 1] [3 2]]))))
    (is (false? (run (done 5 :catch-up [[3 2]]))) "sót")
    (is (false? (run (done 5 :catch-up [[2 1] [2 1] [3 2]]))) "trùng")
    (is (false? (run (done 5 :catch-up [[3 2] [2 1]]))) "sai thứ tự")
    (is (= :unknown (run (done 5 :watch [[2 1]]))) "chưa đuổi kịp, chưa thể nói là sót")
    (is (false? (run (done 5 :watch [[3 2]]))) "chưa đuổi kịp nhưng đã sót ở giữa")))

(deftest doc-su-kien
  (is (= [[7 42]] (watch/parse-events
                    "{\"result\":{\"events\":[{\"kv\":{\"mod_revision\":\"7\",\"value\":\"NDI=\"}}]}}")))
  (is (empty? (watch/parse-events "{\"result\":{\"created\":true}}"))))

(deftest bang-chung-van-hanh
  (is (nil?  (faults/mismatch {:f :compact :value {:proof :compacted}})))
  (is (some? (faults/mismatch {:f :compact :value {:proof :old-revision-still-readable}})))
  (is (nil?  (faults/mismatch {:f :remove-member :value {:node "n1" :members ["n2"]}})))
  (is (some? (faults/mismatch {:f :remove-member :value {:node "n1" :members ["n1" "n2"]}})))
  (is (some? (faults/mismatch {:f :add-member :value {:node "n1" :members ["n1"] :serving false}})))
  (is (nil?  (faults/mismatch {:f :add-member :value {:skipped "no leader"}}))))
