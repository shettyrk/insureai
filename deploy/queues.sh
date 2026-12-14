#!/bin/sh
set -eu
for queue in insureai.dead insureai.retry insureai.events; do
 case "$queue" in
  insureai.dead) args='{}' ;;
  insureai.retry) args='{"x-message-ttl":30000,"x-dead-letter-exchange":"","x-dead-letter-routing-key":"insureai.events"}' ;;
  insureai.events) args='{"x-dead-letter-exchange":"","x-dead-letter-routing-key":"insureai.dead"}' ;;
 esac
 curl --retry 15 --retry-all-errors --retry-delay 2 -fsS -u "insureai:$(cat /secrets/BROKER_PASSWORD)" -H 'Content-Type: application/json' -X PUT --data "{\"durable\":true,\"arguments\":$args}" "http://rabbit:15672/api/queues/%2F/$queue"
done
