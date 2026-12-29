FROM debian:trixie-slim
ARG ETCD=v3.7.5
RUN apt-get update && apt-get install -y --no-install-recommends \
      ca-certificates curl iproute2 iptables iputils-ping netcat-openbsd openssh-server procps psmisc sudo \
 && mkdir -p /run/sshd /opt/etcd \
 && curl -fsSL https://github.com/etcd-io/etcd/releases/download/$ETCD/etcd-$ETCD-linux-amd64.tar.gz \
  | tar xz -C /opt/etcd --strip-components=1 \
 && echo 'root:root' | chpasswd \
 && printf 'PermitRootLogin yes\nUseDNS no\nAuthorizedKeysFile /keys/id_ed25519.pub\nMaxSessions 100\nMaxStartups 100\n' > /etc/ssh/sshd_config.d/lab.conf
CMD ["/usr/sbin/sshd", "-D"]
