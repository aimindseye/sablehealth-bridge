# M4 final Detekt correction

2026-12-03. Local candidate `25257cbdd0b718c74d4d9c188c9dabfe0cc2d4c0`, tree `089e950bc73de30bd51c1235534a4b70ac5ab2a1`. Evidence archive SHA-256: `9fd30a52b20411669d65d22911f73454c3ab851a08393dca0a60342fabe19276` (86 entries verified). No personal health data in repository.

Local previous-candidate results: 45 Python tests passed; M4 JUnit XML confirms 49 app and 13 core tests, zero failures/errors/skips. Gradle completed debug/release assembly, instrumentation assembly, Android lint, ktlint and coverage generation. Overall combined coverage 87.64%, app combined 86.29%, core combined 94.48%; differential app 1505/1785 (84.31%), core 414/433 (95.61%). Both original coverage gates passed. Core Detekt clean; app Detekt one MaxLineLength finding at M4HealthGateway.kt:15. Overall Gradle result nonzero; publication withheld.

Correction: wrap the existing interface declaration using a multiline parameter list and trailing comma. No behavior, API signature, dependency, permission, security or test change intended. Re-run formatter, original static contract, Python tests, complete Android gate, both original coverage gates and clean-tree checks before a fast-forward push to existing draft PR #24. Fresh local results and GitHub CI remain required; previous results do not qualify the new commit. Independent ai-g732 and signed Titan 2 acceptance remain pending. Do not merge held M3.5 PRs independently. Owner alone merges.

## Formatter-scope recovery

The first completion attempt stopped after successful ktlint formatting with `FORMAT_SCOPE_DRIFT`; the evidence archive contained no fresh build results or post-format diff. The original 128-character declaration fits ktlint's limit but not Detekt's. Replacing it with a type-equivalent Kotlin alias avoids dependence on wrapping. No behavior, permission, dependency or quality policy changes. This recovery preserves the strict change inventory and captures the actual diff on HOLD. Fresh formatting, full Gradle, both coverage gates and remote CI remain required.
