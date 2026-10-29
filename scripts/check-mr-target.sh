#!/bin/sh
set -eu

source_branch=${CI_MERGE_REQUEST_SOURCE_BRANCH_NAME:?Missing MR source branch}
target_branch=${CI_MERGE_REQUEST_TARGET_BRANCH_NAME:?Missing MR target branch}

if [ "$target_branch" = dev ]; then
    printf '%s\n' 'MR target accepted: dev is the integration branch.'
elif [ "$target_branch" = main ] && [ "$source_branch" = dev ]; then
    printf '%s\n' 'MR target accepted: dev to main is the release flow.'
else
    printf '%s\n' 'Feature and fix MRs must target dev. Only a release MR from dev may target main.' >&2
    exit 1
fi
