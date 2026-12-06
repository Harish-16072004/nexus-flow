#!/bin/bash
set -euo pipefail

awslocal s3 mb "s3://${NEXUS_S3_INBOUND_BUCKET:-nexusflow-inbound-local}" || true
awslocal s3 mb "s3://${NEXUS_S3_DEADLETTER_BUCKET:-nexusflow-deadletter-local}" || true
