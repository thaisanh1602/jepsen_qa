(ns jepsen.etcdlab.client-test
  "Test cách phân loại kết quả bằng một etcd giả, không cần cụm thật."
  (:require [cheshire.core :as json]
            [clojure.test :refer [deftest is testing]]
            [jepsen.etcdlab.client :as c]
            [jepsen.etcdlab.register :as reg]
            [jepsen.independent :as independent]
            [org.httpkit.server :as server])
  (:import (java.net ServerSocket)))

(defn with-fake
  "Dựng server giả trả về response, rồi chạy op. Mặc định chờ rất lâu để máy chậm
  không làm hỏng test; chỉ test hết giờ mới dùng giới hạn ngắn."
  [handler op & {:keys [timeout] :or {timeout 60000}}]
  (let [s    (server/run-server handler {:port 0 :ip "127.0.0.1" :legacy-return-value? false})
        base (c/url "127.0.0.1" (server/server-port s))]
    (try (binding [c/*timeout-ms* timeout]
           (reg/run-op base false (update op :value #(independent/tuple 7 %))))
         (finally (server/server-stop! s {:timeout 0})))))

(defn reply [status body] (constantly {:status status :body (json/generate-string body)}))
(def write {:f :write :value 3})
(def cas   {:f :cas :value [1 2]})
(def rd    {:f :read :value nil})

(deftest thanh-cong
  (is (= :ok (:type (with-fake (reply 200 {}) write))))
  (is (= [7 5] (:value (with-fake (reply 200 {:kvs [{:value (c/b64 5)}]}) rd))))
  (testing "khóa chưa có dữ liệu là :missing, không phải nil"
    (is (= [7 :missing] (:value (with-fake (reply 200 {}) rd))))))

(deftest cas-tra-ve-dung-loai
  (is (= :ok   (:type (with-fake (reply 200 {:succeeded true}) cas))))
  (testing "etcd bỏ hẳn trường succeeded khi điều kiện không khớp"
    (is (= :fail (:type (with-fake (reply 200 {}) cas))))))

(deftest khong-ket-noi-duoc
  (let [port (with-open [s (ServerSocket. 0)] (.getLocalPort s))    ; cổng vừa đóng
        op   (reg/run-op (c/url "127.0.0.1" port) false
                       (assoc write :value (independent/tuple 7 3)))]
    (is (= :fail (:type op)))))

(deftest het-gio
  (let [cham (fn [_] (Thread/sleep 3000) {:status 200 :body "{}"})
        chay #(with-fake cham % :timeout 200)]
    (is (= :info (:type (chay write))) "ghi: không rõ đã thực hiện chưa")
    (is (= :info (:type (chay cas))))
    (is (= :fail (:type (chay rd))) "đọc: bỏ qua được")))

(deftest etcd-bao-loi
  (testing "etcd có thể đã nhận lệnh rồi mới báo lỗi"
    (is (= :info (:type (with-fake (reply 503 {:message "etcdserver: request timed out"}) write))))
    (is (= :info (:type (with-fake (reply 503 {:message "etcdserver: leader changed"}) write)))))
  (testing "etcd từ chối ngay từ đầu"
    (is (= :fail (:type (with-fake (reply 503 {:message "etcdserver: too many requests"}) write))))))
