#!/usr/bin/env bash
set -euo pipefail
: "${AWS_REGION:?}" "${API_REPO:?}" "${PORTAL_REPO:?}" "${REGISTRY:?}" "${GITHUB_SHA:?}" "${CLUSTER:?}" "${SUBNETS:?}" "${GROUP:?}"
: "${EXECUTION_ROLE:?}" "${TASK_ROLE:?}" "${APP_SECRET:?}" "${MIGRATION_SECRET:?}" "${DB_URL:?}" "${TARGET:?}" "${REDIS:?}" "${SCANNER:?}" "${STACK:?}"
for component in backend frontend; do
  repo="$API_REPO"
  if [[ "$component" == frontend ]]; then repo="$PORTAL_REPO"; fi
  image="$REGISTRY/$repo:$GITHUB_SHA"
  docker build --tag "$image" "$component"
  docker push "$image"
done
digest() { aws ecr describe-images --repository-name "$1" --image-ids "imageTag=$GITHUB_SHA" --query 'imageDetails[0].imageDigest' --output text; }
export API_IMAGE="$REGISTRY/$API_REPO@$(digest "$API_REPO")"
portal_image="$REGISTRY/$PORTAL_REPO@$(digest "$PORTAL_REPO")"
release_dir="$(mktemp -d)"
trap 'rm -rf "$release_dir"' EXIT
python3 - "$release_dir" <<'PY'
import json,os,pathlib,sys
out=pathlib.Path(sys.argv[1]); e=os.environ
task=dict(family='insureai-migration',networkMode='awsvpc',requiresCompatibilities=['FARGATE'],cpu='512',memory='1024',
          executionRoleArn=e['EXECUTION_ROLE'],taskRoleArn=e['TASK_ROLE'],containerDefinitions=[
          dict(name='migrate',image=e['API_IMAGE'],essential=True,command=['--migrate-only'],
               environment=[dict(name='DATABASE_URL',value=e['DB_URL']),dict(name='DATABASE_USER',value='insureai_owner')],
               secrets=[dict(name='DATABASE_PASSWORD',valueFrom=e['MIGRATION_SECRET'])])])
network=dict(awsvpcConfiguration=dict(subnets=e['SUBNETS'].split(','),securityGroups=[e['GROUP']],assignPublicIp='DISABLED'))
(out/'migration.json').write_text(json.dumps(task));(out/'network.json').write_text(json.dumps(network))
PY
task_def="$(aws ecs register-task-definition --cli-input-json "file://$release_dir/migration.json" --query taskDefinition.taskDefinitionArn --output text)"
task="$(aws ecs run-task --cluster "$CLUSTER" --launch-type FARGATE --task-definition "$task_def" --network-configuration "file://$release_dir/network.json" --query 'tasks[0].taskArn' --output text)"
[[ "$task" == arn:* ]]
aws ecs wait tasks-stopped --cluster "$CLUSTER" --tasks "$task"
exit_code="$(aws ecs describe-tasks --cluster "$CLUSTER" --tasks "$task" --query 'tasks[0].containers[0].exitCode' --output text)"
[[ "$exit_code" == 0 ]]
aws cloudformation deploy --stack-name "$STACK" --template-file deploy/aws-service.yaml --no-fail-on-empty-changeset \
  --parameter-overrides "Cluster=$CLUSTER" "Subnets=$SUBNETS" "SecurityGroup=$GROUP" "TargetGroup=$TARGET" \
  "ExecutionRole=$EXECUTION_ROLE" "TaskRole=$TASK_ROLE" "AppSecret=$APP_SECRET" "ApiImage=$API_IMAGE" "PortalImage=$portal_image" \
  "DatabaseUrl=$DB_URL" "RedisHost=$REDIS" "ScannerHost=$SCANNER"
