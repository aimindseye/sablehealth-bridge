"""Bounded retry of CI builds for explicitly recognized dependency resolution failures."""
import argparse
import re
import subprocess
import sys
import time

COMMAND = (
    'gradle', '--no-daemon', '--console=plain', '--no-build-cache', '--rerun-tasks',
    '--continue',
    ':core:test', ':core:jacocoTestReport', ':app:createDebugUnitTestCoverageReport',
    ':app:assembleDebug', ':app:assembleDebugAndroidTest', ':app:assembleRelease', ':app:lintDebug', ':app:lintRelease',
    'detekt', 'ktlintCheck',
)
SONAR_COMMAND = (
    'gradle', '--no-daemon', '--console=plain', '--no-build-cache', '--rerun-tasks',
    ':core:test', ':core:jacocoTestReport', ':app:createDebugUnitTestCoverageReport',
    ':app:assembleDebug', ':app:lintDebug',
)
DELAYS = (30, 90)
KOTLIN_PLUGIN = "Plugin [id: 'org.jetbrains.kotlin.jvm', version: '2.4.21', apply: false] was not found"
KOTLIN_MARKER = (
    "could not resolve plugin artifact "
    "'org.jetbrains.kotlin.jvm:org.jetbrains.kotlin.jvm.gradle.plugin:2.4.21'"
)
KOTLIN_DIRECT_PLUGIN = (
    "Plugin [id: 'org.jetbrains.kotlin.jvm', version: '2.4.21', "
    "artifact: 'org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21', apply: false] was not found"
)
KOTLIN_DIRECT_ARTIFACT = (
    "could not resolve plugin artifact "
    "'org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21'"
)
RATE_LIMIT = re.compile(
    r"Could not GET 'https://repo\.maven\.apache\.org/maven2/[^'\r\n]+'\. "
    r'Received status code 429 from server: Too Many Requests'
)


def retryable(log):
    requests = [line for line in log.splitlines() if 'Could not GET ' in line]
    return (
        log.count('FAILURE: Build failed with an exception.') == 1
        and log.count('Execution failed for task ') == 1
        and 'Could not resolve all files for configuration ' in log
        and 'Could not download ' in log
        and bool(requests)
        and all(RATE_LIMIT.search(line) for line in requests)
    )


def retryable_plugin_marker(log):
    # Match either exact pinned marker/implementation failure. The direct
    # useModule mapping emits a different header and artifact coordinate.
    # Never retry a task, test or analyzer failure.
    return (
        log.count('FAILURE: Build failed with an exception.') == 1
        and log.count('* What went wrong:') == 1
        and (
            (KOTLIN_PLUGIN in log and KOTLIN_MARKER in log)
            or (KOTLIN_DIRECT_PLUGIN in log and KOTLIN_DIRECT_ARTIFACT in log)
        )
        and 'Execution failed for task ' not in log
        and not any(line.lstrip().startswith('> Task ') for line in log.splitlines())
    )


def run_once(command):
    lines = []
    with subprocess.Popen(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                          text=True, encoding='utf-8', errors='replace') as process:
        for line in process.stdout:
            print(line, end='', flush=True)
            lines.append(line)
        return process.wait(), ''.join(lines)


def run_gate(run=run_once, pause=time.sleep, command=COMMAND):
    for attempt in range(len(DELAYS) + 1):
        code, log = run(command)
        if code == 0:
            return 0
        reason = None
        if retryable(log):
            reason = 'MAVEN_429'
        elif retryable_plugin_marker(log):
            reason = 'KOTLIN_DIRECT_ARTIFACT' if KOTLIN_DIRECT_PLUGIN in log else 'KOTLIN_MARKER'
        if attempt == len(DELAYS) or reason is None:
            return code
        delay = DELAYS[attempt]
        print(f'CI_{reason}_RETRY attempt={attempt + 2} delay={delay}s', flush=True)
        pause(delay)
    raise AssertionError('unreachable retry state')


def main(argv=()):
    parser = argparse.ArgumentParser()
    parser.add_argument('--sonar', action='store_true')
    args = parser.parse_args(argv)
    if args.sonar:
        return run_gate(command=SONAR_COMMAND)
    return run_gate()


if __name__ == '__main__':
    raise SystemExit(main(sys.argv[1:]))
