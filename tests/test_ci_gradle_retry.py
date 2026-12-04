"""Exercise bounded retry behavior without downloading dependencies."""
import contextlib
import io
from pathlib import Path
import sys
import unittest
from unittest.mock import patch

from tools import ci_gradle_retry as gate

LIMIT = """FAILURE: Build failed with an exception.
Execution failed for task ':app:testDebugUnitTest'.
> Could not resolve all files for configuration ':app:debugUnitTestRuntimeClasspath'.
> Could not download fixture.jar
> Could not GET 'https://repo.maven.apache.org/maven2/example/fixture.jar'. Received status code 429 from server: Too Many Requests
"""

MARKER = """FAILURE: Build failed with an exception.

* Where:
Build file '/runner/work/build.gradle.kts' line: 17

* What went wrong:
Plugin [id: 'org.jetbrains.kotlin.jvm', version: '2.4.21', apply: false] was not found in any of the following sources:
- Plugin Repositories (could not resolve plugin artifact 'org.jetbrains.kotlin.jvm:org.jetbrains.kotlin.jvm.gradle.plugin:2.4.21')
"""


class RetryTests(unittest.TestCase):
    def exercise(self, outcomes, command=gate.COMMAND):
        calls, delays = [], []
        pending = iter(outcomes)

        def run(command):
            calls.append(command)
            return next(pending)

        with contextlib.redirect_stdout(io.StringIO()):
            result = gate.run_gate(run=run, pause=delays.append, command=command)
        self.assertTrue(all(actual == command for actual in calls))
        return result, len(calls), delays

    def test_success_and_single_retry(self):
        self.assertEqual(self.exercise([(0, '')]), (0, 1, []))
        self.assertEqual(self.exercise([(1, LIMIT), (0, '')]), (0, 2, [30]))

    def test_bounded_failure_and_no_retry_for_real_violation(self):
        self.assertEqual(self.exercise([(1, LIMIT)] * 3), (1, 3, [30, 90]))
        self.assertEqual(self.exercise([(2, 'ktlint FAILED')]), (2, 1, []))
        self.assertEqual(self.exercise([(1, LIMIT), (3, 'detekt FAILED')]), (3, 2, [30]))

    def test_narrow_failure_classification(self):
        self.assertTrue(gate.retryable(LIMIT))
        for old, new in (
            ('FAILURE: Build failed with an exception.', ''),
            ('Execution failed for task ', 'Error in task '),
            ('Could not resolve all files for configuration ', 'Cannot resolve '),
            ('Could not download ', 'Other problem '),
            ('Could not GET ', 'Request '),
            ('repo.maven.apache.org', 'example.invalid'),
            ('429', '403'),
        ):
            with self.subTest(old=old):
                self.assertFalse(gate.retryable(LIMIT.replace(old, new)))
        self.assertFalse(gate.retryable(LIMIT + LIMIT))
        mixed = LIMIT + "Execution failed for task ':core:ktlintTestSourceSetCheck'.\n"
        self.assertEqual(self.exercise([(1, mixed)]), (1, 1, []))
        self.assertFalse(gate.retryable(LIMIT + "Could not GET 'https://example.invalid/a'\n"))

    def test_exact_marker_classification(self):
        self.assertTrue(gate.retryable_plugin_marker(MARKER))
        for changed in (
            MARKER.replace('2.4.21', '2.4.20'),
            MARKER.replace('org.jetbrains.kotlin.jvm', 'org.jetbrains.kotlin.plugin.compose'),
            MARKER.replace('* What went wrong:', '* Try:'),
            MARKER.replace('could not resolve plugin artifact', 'Other problem'),
            MARKER + MARKER,
            MARKER + "Execution failed for task ':app:testDebugUnitTest'.\n",
            MARKER + '> Task :app:compileDebugKotlin FAILED\n',
        ):
            with self.subTest(changed=changed):
                self.assertFalse(gate.retryable_plugin_marker(changed))

    def test_sonar_retries_only_recognized_failures_and_preserves_exit(self):
        command = gate.SONAR_COMMAND
        self.assertEqual(self.exercise([(1, MARKER), (0, '')], command), (0, 2, [30]))
        self.assertEqual(self.exercise([(1, LIMIT), (1, MARKER), (0, '')], command), (0, 3, [30, 90]))
        self.assertEqual(self.exercise([(1, MARKER)] * 3, command), (1, 3, [30, 90]))
        self.assertEqual(self.exercise([(1, MARKER), (9, 'test FAILED')], command), (9, 2, [30]))

    def test_sonar_command_and_workflow_boundary(self):
        with patch.object(gate, 'run_gate', return_value=7) as run:
            self.assertEqual(gate.main(['--sonar']), 7)
            run.assert_called_once_with(command=gate.SONAR_COMMAND)
        self.assertEqual(gate.SONAR_COMMAND, (
            'gradle', '--no-daemon', '--console=plain', '--no-build-cache', '--rerun-tasks',
            ':core:test', ':core:jacocoTestReport', ':app:createDebugUnitTestCoverageReport',
            ':app:assembleDebug', ':app:lintDebug',
        ))
        workflow = (Path(__file__).resolve().parents[1] / '.github/workflows/sonar.yml').read_text()
        for required in (
            'cache-disabled: true',
            'python3 -B tools/ci_gradle_retry.py --sonar',
            'python3 tools/check-coverage.py',
            'python3 tools/check_new_code_coverage.py',
            '-Dsonar.qualitygate.wait=true',
        ):
            self.assertIn(required, workflow)

    def test_subprocess_stream_and_exit(self):
        with contextlib.redirect_stdout(io.StringIO()) as output:
            code, log = gate.run_once((sys.executable, '-c', 'print("fixture"); raise SystemExit(7)'))
        self.assertEqual((code, log, output.getvalue()), (7, 'fixture\n', 'fixture\n'))

    def test_main_and_full_command(self):
        with patch.object(gate, 'run_gate', return_value=7):
            self.assertEqual(gate.main(), 7)
        self.assertEqual(gate.COMMAND[:6], (
            'gradle', '--no-daemon', '--console=plain', '--no-build-cache', '--rerun-tasks', '--continue',
        ))
        self.assertEqual(gate.COMMAND[6:], (
            ':core:test', ':core:jacocoTestReport', ':app:createDebugUnitTestCoverageReport',
            ':app:assembleDebug', ':app:assembleDebugAndroidTest', ':app:assembleRelease',
            ':app:lintDebug', ':app:lintRelease',
            'detekt', 'ktlintCheck',
        ))


if __name__ == '__main__':
    unittest.main()
