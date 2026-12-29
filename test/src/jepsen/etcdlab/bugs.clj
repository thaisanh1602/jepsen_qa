(ns jepsen.etcdlab.bugs
  "Các lỗi CỐ Ý cài vào bài test, để xem bài test có tự phát hiện không.
  Chỉ bật bằng tùy chọn --bug, bình thường không dùng."
  (:require [jepsen [client :as client] [nemesis :as n]]))

(defn mislabel
  "Đổi kết quả \"không rõ\" thành type khác, như một client viết ẩu."
  [op type]
  (if (= :info (:type op)) (assoc op :type type) op))

(defrecord BuggyClient [inner type]
  client/Client
  (open!     [this test node] (assoc this :inner (client/open! inner test node)))
  (setup!    [_ test] (client/setup! inner test))
  (invoke!   [_ test op] (mislabel (client/invoke! inner test op) type))
  (teardown! [_ test] (client/teardown! inner test))
  (close!    [_ test] (client/close! inner test)))

(defrecord FakeNemesis [inner]          ; nói là đã cắt mạng, nhưng không làm gì
  n/Reflection
  (fs [_] (n/fs inner))
  n/Nemesis
  (setup!    [_ test] (->FakeNemesis (n/setup! inner test)))
  (invoke!   [_ _ op]
    (assoc op :value (case (:f op)
                       :start-partition [:isolated {"n1" #{"n2"} "n2" #{"n1"}}]
                       :stop-partition  :network-healed
                       {"n1" ""})))
  (teardown! [_ test] (n/teardown! inner test)))

(def bugs #{:timeout-ok :timeout-fail :fake-faults
            :drop-adds       ; bài set: thỉnh thoảng quên ghi mà vẫn báo :ok
            :skip-event      ; watch: nối lại sai chỗ, bỏ qua một revision
            :no-compare      ; append và bank: ghi mà không xem có ai vừa sửa
            })

(defn wrap-client [client bug]
  (case bug
    :timeout-ok   (->BuggyClient client :ok)
    :timeout-fail (->BuggyClient client :fail)
    client))

(defn wrap-nemesis [nemesis bug]
  (if (= :fake-faults bug) (->FakeNemesis nemesis) nemesis))
