(ns jepsen.etcdlab.client
  "Phần 2 - Client: gọi API v3 của etcd và phân loại kết quả."
  (:require [cheshire.core :as json]
            [clojure.string :as str]
            [org.httpkit.client :as http])
  (:import (java.net ConnectException)
           (java.util Base64)))

;; ---------- Gọi HTTP ----------
(defn url [node port] (str "http://" node ":" port))
(defn b64 [x] (.encodeToString (Base64/getEncoder) (.getBytes (str x))))
(defn unb64-str [s] (String. (.decode (Base64/getDecoder) ^String s)))
(defn unb64 [s] (parse-long (unb64-str s)))

(def ^:dynamic *timeout-ms* 2000)    ; quá giờ này thì coi là không rõ kết quả

(defn call!
  "Gửi JSON tới etcd. Trả về map kết quả, hoặc ném lỗi."
  [base path body]
  (let [{:keys [status error body]}
        @(http/post (str base "/v3/" path)
                    {:body (json/generate-string body) :timeout *timeout-ms* :as :text})]
    (cond error             (throw error)
          (not= 200 status) (throw (ex-info (str body) {:etcd-error body}))
          :else             (json/parse-string body true))))

(defn leader?
  "Node này có tự nhận là trưởng nhóm không? Không trả lời thì coi là không."
  [node]
  (try (let [r (call! (url node 2379) "maintenance/status" {})]
         (and (some? (:leader r))
              (= (:leader r) (get-in r [:header :member_id]))))
       (catch Exception _ false)))

;; ---------- Giao dịch lạc quan: đọc, tính toán, rồi chỉ ghi nếu chưa ai sửa ----------
(defn snapshot!
  "Đọc nhiều khóa trong MỘT giao dịch, nên các giá trị thuộc cùng một thời điểm.
  Trả về khóa -> {:value chuỗi JSON đã đọc hoặc nil, :rev số lần sửa cuối}."
  [base ks]
  (let [r (call! base "kv/txn" {:success (for [k ks] {:request_range {:key (b64 k)}})})]
    (zipmap ks (for [{{[kv] :kvs} :response_range} (:responses r)]
                 {:value (some-> kv :value unb64-str json/parse-string)
                  :rev   (:mod_revision kv "0")}))))      ; "0": khóa chưa tồn tại

(defn commit!
  "Ghi các giá trị mới nếu mọi khóa trong snap chưa bị ai sửa. true nếu đã ghi.
  check? = false là bỏ điều kiện so sánh: một lỗi cố ý để kiểm tra bài test."
  [base snap writes check?]
  (boolean (:succeeded
    (call! base "kv/txn"
           {:compare (when check?
                       (for [[k {:keys [rev]}] snap]
                         {:key (b64 k) :target "MOD" :result "EQUAL" :mod_revision rev}))
            :success (for [[k v] writes]
                       {:request_put {:key (b64 k) :value (b64 (json/generate-string v))}})}))))

;; ---------- Phân loại lỗi: phần quan trọng nhất ----------
(defn error-type
  ":fail nghĩa là CHẮC CHẮN lệnh không được thực hiện. Còn nghi ngờ thì là :info."
  [f e]
  (cond (= f :read)                    :fail   ; đọc không đổi dữ liệu, bỏ qua được
        (:definite (ex-data e))        :fail   ; hỏng ở bước đọc, chưa ghi gì
        (instance? ConnectException e) :fail   ; không kết nối được: lệnh chưa gửi đi
        (str/includes? (str (ex-message e)) "too many requests")
                                       :fail   ; etcd từ chối trước khi xử lý
        :else                          :info)) ; hết giờ, đứt giữa chừng, đổi trưởng nhóm...

(defn definite
  "Bọc bước đọc đầu giao dịch: hỏng ở đây thì chắc chắn chưa ghi gì."
  [f]
  (try (f) (catch Exception e
             (throw (ex-info (or (ex-message e) (str (class e))) {:definite true} e)))))

(defn guard
  "Chạy f. Nếu có lỗi thì trả op với :type theo error-type.
  kind là :read khi thao tác chắc chắn chưa ghi gì."
  [op kind f]
  (try (f)
       (catch Exception e
         (assoc op :type (error-type kind e) :error (or (ex-message e) (str (class e)))))))
