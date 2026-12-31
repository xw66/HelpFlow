#!/bin/sh
set -eu
sh mqadmin updateTopic -n rocketmq-nameserver:9876 -c HelpFlow -t helpflow-events -r 4 -w 4
sh mqadmin updateSubGroup -n rocketmq-nameserver:9876 -c HelpFlow -g helpflow-consumers
