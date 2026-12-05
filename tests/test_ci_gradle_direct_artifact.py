"""Reproduce the exact R8.1 Gradle configuration failure without network calls."""
import contextlib
import io
import unittest

from tools import ci_gradle_retry as gate

# Configuration failure text from Android job 145849072972, with timestamps removed.
DIRECT = """FAILURE: Build failed with an exception.

* Where:
Build file '/home/runner/work/sablehealth-bridge/sablehealth-bridge/build.gradle.kts' line: 17

* What went wrong:
Plugin [id: 'org.jetbrains.kotlin.jvm', version: '2.4.21', artifact: 'org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21', apply: false] was not found in any of the following sources:
- Gradle Core Plugins (plugin is not in 'org.gradle' namespace)
- Included Builds (No included builds contain this plugin)
- Plugin Repositories (could not resolve plugin artifact 'org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21')
  Searched in the following repositories:
    Google
    MavenRepo
    Gradle Central Plugin Repository
"""


class DirectArtifactRetryTests(unittest.TestCase):
    def exercise(self, results, command=gate.COMMAND):
        pending = iter(results)
        calls, delays = [], []

        def run(actual):
            calls.append(actual)
            return next(pending)

        with contextlib.redirect_stdout(io.StringIO()) as output:
            code = gate.run_gate(run=run, pause=delays.append, command=command)
        self.assertTrue(all(actual == command for actual in calls))
        return code, len(calls), delays, output.getvalue()

    def test_actual_failure_and_successful_retry(self):
        self.assertTrue(gate.retryable_plugin_marker(DIRECT))
        for command in (gate.COMMAND, gate.SONAR_COMMAND):
            with self.subTest(command=command):
                code, calls, delays, log = self.exercise([(1, DIRECT), (0, '')], command)
                self.assertEqual((code, calls, delays), (0, 2, [30]))
                self.assertIn('CI_KOTLIN_DIRECT_ARTIFACT_RETRY attempt=2 delay=30s', log)

    def test_exhaustion_returns_failure(self):
        code, calls, delays, _ = self.exercise([(1, DIRECT), (1, DIRECT), (7, DIRECT)])
        self.assertEqual((code, calls, delays), (7, 3, [30, 90]))

    def test_no_retry_of_mismatched_or_real_quality_failure(self):
        for changed in (
            DIRECT.replace('2.4.21', '2.4.20'),
            DIRECT.replace('org.jetbrains.kotlin.jvm', 'org.jetbrains.kotlin.plugin.compose'),
            DIRECT.replace('artifact: ', 'other: '),
            DIRECT.replace("artifact 'org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21'",
                           "artifact 'org.jetbrains.kotlin.jvm:org.jetbrains.kotlin.jvm.gradle.plugin:2.4.21'"),
            DIRECT.replace('* What went wrong:', '* Try:'),
            DIRECT + DIRECT,
            DIRECT + "Execution failed for task ':app:testDebugUnitTest'.\n",
            DIRECT + '> Task :app:detekt FAILED\n',
        ):
            with self.subTest(changed=changed):
                self.assertFalse(gate.retryable_plugin_marker(changed))
                self.assertEqual(self.exercise([(5, changed)])[:3], (5, 1, []))

    def test_existing_marker_and_rate_limit_behavior_preserved(self):
        marker = DIRECT.replace(
            ", artifact: 'org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21'", '',
        ).replace(
            "artifact 'org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21'",
            "artifact 'org.jetbrains.kotlin.jvm:org.jetbrains.kotlin.jvm.gradle.plugin:2.4.21'",
        )
        code, calls, delays, log = self.exercise([(1, marker), (0, '')])
        self.assertEqual((code, calls, delays), (0, 2, [30]))
        self.assertIn('CI_KOTLIN_MARKER_RETRY', log)
        rate = (
            "FAILURE: Build failed with an exception.\n"
            "Execution failed for task ':app:testDebugUnitTest'.\n"
            "Could not resolve all files for configuration ':app:debugUnitTestRuntimeClasspath'.\n"
            "Could not download fixture.jar\n"
            "Could not GET 'https://repo.maven.apache.org/maven2/example/fixture.jar'. "
            "Received status code 429 from server: Too Many Requests\n"
        )
        code, calls, delays, log = self.exercise([(1, rate), (0, '')])
        self.assertEqual((code, calls, delays), (0, 2, [30]))
        self.assertIn('CI_MAVEN_429_RETRY', log)

    def test_later_real_failure_stops_immediately(self):
        self.assertEqual(self.exercise([(1, DIRECT), (9, 'ktlint FAILED')])[:3], (9, 2, [30]))


if __name__ == '__main__':
    unittest.main()
