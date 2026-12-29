(defproject etcdlab "0.1.0"
  :main jepsen.etcdlab
  :test-paths ["test"]
  :jvm-opts ["-Xmx1400m" "-Djava.awt.headless=true"
             "--enable-native-access=ALL-UNNAMED"]
  :dependencies [[org.clojure/clojure "1.12.7"]
                 [jepsen "0.3.16"]
                 [cheshire "6.1.0"]])
