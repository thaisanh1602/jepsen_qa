(ns jepsen.etcdlab.db
  "Phần 1 - DB: chạy, giết, treo và dọn etcd trên từng node."
  (:require [clojure.string :as str]
            [jepsen [control :as c] [db :as db]]
            [jepsen.control.util :as cu]
            [jepsen.etcdlab.client :as client]))

(def dir "/opt/etcd")
(def bin (str dir "/etcd"))
(def pid (str dir "/etcd.pid"))
(def log (str dir "/etcd.log"))
(def data (str dir "/data"))

(defn start-etcd!
  "Mặc định là cụm mới gồm mọi node. Khi thêm node vào cụm đang chạy thì truyền danh
  sách thành viên và :existing. Nếu đã có thư mục data, etcd bỏ qua hai giá trị này."
  ([test node] (start-etcd! test node (:nodes test) :new))
  ([_ node members state]
  (let [peer #(client/url % 2380)]
    (cu/start-daemon! {:logfile log :pidfile pid :chdir dir}
      bin
      :--name node
      :--data-dir data
      :--listen-peer-urls "http://0.0.0.0:2380"
      :--listen-client-urls "http://0.0.0.0:2379"
      :--advertise-client-urls (client/url node 2379)
      :--initial-advertise-peer-urls (peer node)
      :--initial-cluster-state state
      :--initial-cluster (str/join "," (map #(str % "=" (peer %)) members))))))

(defn signal!
  "Gửi tín hiệu cho etcd theo đúng tên tiến trình. Không dùng cu/grepkill! vì nó
  tìm chữ \"etcd\" trong cả dòng lệnh, nên đôi khi giết nhầm chính lệnh của nó."
  [sig]
  (c/exec :killall :-q :-s sig "etcd" (c/lit "||") :true))

(defrecord Etcd []
  db/DB
  (setup! [_ test node]
    (start-etcd! test node)
    (cu/await-tcp-port 2379)
    (c/exec :curl :-sf :--retry 30 :--retry-delay 1 :--retry-all-errors
            "http://localhost:2379/health"))
  (teardown! [_ _ _]
    (cu/stop-daemon! bin pid)
    (c/exec :rm :-rf data log))

  db/Process
  (start! [_ test node] (start-etcd! test node))
  (kill!  [_ _ _] (signal! :KILL))

  db/Pause
  (pause!  [_ _ _] (signal! :STOP))
  (resume! [_ _ _] (signal! :CONT))

  db/Primary                            ; để nemesis biết node nào là trưởng nhóm
  (primaries [_ test] (filterv client/leader? (:nodes test)))
  (setup-primary! [_ _ _])

  db/LogFiles
  (log-files [_ _ _] [log]))
