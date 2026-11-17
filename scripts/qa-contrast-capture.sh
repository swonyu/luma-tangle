#!/bin/bash
# Prepared only. Run after publisher completion/cleanup and a coordinated Luma window.
set -euo pipefail
cd "$(dirname "$0")/.."
run=${1:?Supply an unused run name}
exec /bin/bash scripts/qa-continuation.sh compact "$run" \
  -only-testing:LumenWeaveUITests/LumaTangleUITests/testAutomatedAccessibilityHome \
  -only-testing:LumenWeaveUITests/LumaTangleUITests/testAutomatedAccessibilityHomeFooter \
  -only-testing:LumenWeaveUITests/LumaTangleUITests/testAutomatedAccessibilitySettings \
  -only-testing:LumenWeaveUITests/LumaTangleUITests/testAutomatedAccessibilityPuzzle \
  -only-testing:LumenWeaveUITests/LumaTangleUITests/testLargeTextAndLandscape \
  -only-testing:LumenWeaveUITests/LumaTangleUITests/testSixBySixLandscapeBoardAndActionsRemainReachable
