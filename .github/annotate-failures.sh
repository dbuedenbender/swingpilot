#!/usr/bin/env bash
# Writes the failed tests of the surefire reports as one annotation of the job, so they can be read on the pull
# request without opening the log.
set -uo pipefail

text="$(find . -path '*/target/surefire-reports/*.txt' -exec grep -hE -A 12 '<<< (FAILURE|ERROR)!' {} + \
  | grep -vE '^(Tests run:|--$)|^\s+at (org\.junit|java\.|jdk\.|sun\.)' | cut -c 1-600 | head -n 150)"
if [ -z "$text" ]; then
  text="no failed test in the surefire reports; see the log"
fi
text="${text//'%'/'%25'}"
text="${text//$'\r'/}"
text="${text//$'\n'/'%0A'}"
echo "::error title=Failed tests::$text"
