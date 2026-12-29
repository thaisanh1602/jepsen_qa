FROM clojure:temurin-21-lein-2.13.1-trixie-slim
RUN apt-get update && apt-get install -y --no-install-recommends \
      git gnuplot-nox graphviz libjna-java openssh-client \
 && printf 'Host *\n  StrictHostKeyChecking no\n  UserKnownHostsFile /dev/null\n  LogLevel ERROR\n' > /etc/ssh/ssh_config.d/lab.conf
