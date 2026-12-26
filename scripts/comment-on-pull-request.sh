#!/usr/bin/env bash
# Used by action.yml. Compares a pull request with the commit it branched from, using counts only:
# frame times from a CI machine mean nothing. Updates its earlier comment instead of adding another.
set -euo pipefail

report="$RUNNER_TEMP/culprit.md"
errors="$RUNNER_TEMP/culprit.log"
base=$(git merge-base "$BASE_SHA" "$HEAD_SHA")

arguments=(compare --project "$PROJECT" --variant "$VARIANT" --base "$base" --head "$HEAD_SHA" --markdown "$report")
if [ -n "$MODULE" ]; then arguments+=(--module "$MODULE"); fi

status=0
"$ACTION_PATH/culprit-cli/build/install/culprit/bin/culprit" "${arguments[@]}" 2> >(tee "$errors" >&2) || status=$?

if [ "$status" -ge 2 ]; then
  {
    echo "<!-- culprit-report -->"
    echo "### Culprit could not compare this pull request"
    echo '```'
    tail -n 15 "$errors"
    echo '```'
  } > "$report"
fi
cat "$report" >> "$GITHUB_STEP_SUMMARY"

comments="repos/$GITHUB_REPOSITORY/issues/$PULL_REQUEST/comments"
earlier=$(gh api --paginate "$comments" \
  --jq '.[] | select(.user.type == "Bot" and (.body | startswith("<!-- culprit-report -->"))) | .id' | sed -n 1p) || earlier=""
if [ -n "$earlier" ]; then
  gh api --silent --method PATCH "repos/$GITHUB_REPOSITORY/issues/comments/$earlier" --field body=@"$report" || commented=no
else
  gh api --silent --method POST "$comments" --field body=@"$report" || commented=no
fi
if [ "${commented:-yes}" = no ]; then
  echo "::warning::Could not comment, which is normal for pull requests from forks. The report is in the job summary."
fi

if [ "$status" -ge 2 ]; then exit "$status"; fi
if [ "$status" -eq 1 ] && [ "$FAIL_ON_REGRESSION" = true ]; then exit 1; fi
