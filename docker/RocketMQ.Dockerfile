FROM apache/rocketmq:5.3.4
USER root
RUN install -d -o 3000 -g 3000 -m 0750 /home/rocketmq/store
USER 3000:3000
