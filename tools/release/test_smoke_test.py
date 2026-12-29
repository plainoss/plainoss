import importlib.util
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location(
    "smoke_test_apk", Path(__file__).with_name("smoke-test-apk.py")
)
smoke = importlib.util.module_from_spec(spec)
spec.loader.exec_module(smoke)


class FindCrashesTest(unittest.TestCase):
    def test_detects_androidx_startup_fatal_exception(self):
        logcat = "\n".join([
            "12-24 18:00:01.000  4200  4200 E AndroidRuntime: FATAL EXCEPTION: main",
            "12-24 18:00:01.000  4200  4200 E AndroidRuntime: Process: app.plainoss.babymonitor, PID: 4200",
            "12-24 18:00:01.000  4200  4200 E AndroidRuntime: java.lang.RuntimeException: Unable to get provider androidx.startup.InitializationProvider",
            "12-24 18:00:01.001  4200  4200 E AndroidRuntime: Caused by: java.lang.RuntimeException: cannot find implementation for androidx.work.impl.WorkDatabase",
        ])
        findings = smoke.find_crashes(logcat, "app.plainoss.babymonitor")
        self.assertEqual(len(findings), 1)
        self.assertIn("WorkDatabase", findings[0])

    def test_ignores_unrelated_and_debug_suffix_crashes(self):
        logcat = "\n".join([
            "12-24 18:00:01.000  1111  1111 E AndroidRuntime: FATAL EXCEPTION: main",
            "12-24 18:00:01.000  1111  1111 E AndroidRuntime: Process: com.google.android.gms, PID: 1111",
            "12-24 18:00:01.000  1111  1111 E AndroidRuntime: java.lang.IllegalStateException: boom",
            "12-24 18:00:02.000  2222  2222 E AndroidRuntime: FATAL EXCEPTION: main",
            "12-24 18:00:02.000  2222  2222 E AndroidRuntime: Process: app.plainoss.babymonitor.debug, PID: 2222",
            "12-24 18:00:02.000  2222  2222 E AndroidRuntime: java.lang.IllegalStateException: debug only",
        ])
        self.assertEqual(smoke.find_crashes(logcat, "app.plainoss.babymonitor"), [])

    def test_detects_subprocess_and_interleaved_crash_blocks(self):
        logcat = "\n".join([
            "12-24 18:00:01.000  1000  1000 E AndroidRuntime: FATAL EXCEPTION: main",
            "12-24 18:00:01.001  2000  2000 E AndroidRuntime: FATAL EXCEPTION: main",
            "12-24 18:00:01.002  1000  1000 E AndroidRuntime: Process: com.example.other, PID: 1000",
            "12-24 18:00:01.003  2000  2000 E AndroidRuntime: Process: app.plainoss.babymonitor:worker, PID: 2000",
            "12-24 18:00:01.004  2000  2000 E AndroidRuntime: java.lang.NoClassDefFoundError: Foo",
        ])
        findings = smoke.find_crashes(logcat, "app.plainoss.babymonitor")
        self.assertEqual(len(findings), 1)
        self.assertIn("NoClassDefFoundError", findings[0])
        self.assertNotIn("com.example.other", findings[0])

    def test_detects_anr_and_native_crash(self):
        anr_log = "12-24 18:00:01.000   500   600 E ActivityManager: ANR in app.plainoss.suntracker (app.plainoss.suntracker/.MainActivity)"
        self.assertEqual(len(smoke.find_crashes(anr_log, "app.plainoss.suntracker")), 1)
        self.assertEqual(smoke.find_crashes(anr_log, "app.plainoss.sun"), [])
        anr_sub = "12-24 18:00:01.000   500   600 E ActivityManager: ANR in app.plainoss.suntracker:worker"
        self.assertEqual(len(smoke.find_crashes(anr_sub, "app.plainoss.suntracker")), 1)
        anr_debug = "12-24 18:00:01.000   500   600 E ActivityManager: ANR in app.plainoss.suntracker.debug"
        self.assertEqual(smoke.find_crashes(anr_debug, "app.plainoss.suntracker"), [])

        wm_anr = (
            "12-24 18:00:01.500   500   600 E WindowManager: "
            "ANR in Window{6677319 u0 app.plainoss.babymonitor/app.plainoss.babymonitor.MainActivity}"
        )
        self.assertEqual(len(smoke.find_crashes(wm_anr, "app.plainoss.babymonitor")), 1)
        self.assertEqual(smoke.find_crashes(wm_anr, "app.plainoss.baby"), [])
        wm_anr_debug = (
            "12-24 18:00:01.500   500   600 E WindowManager: "
            "ANR in Window{6677319 u0 app.plainoss.babymonitor.debug/app.plainoss.babymonitor.MainActivity}"
        )
        self.assertEqual(smoke.find_crashes(wm_anr_debug, "app.plainoss.babymonitor"), [])

        native_log = "\n".join([
            "12-24 18:00:01.000  3333  3333 F libc    : Fatal signal 11 (SIGSEGV), code 1 (SEGV_MAPERR)",
            "12-24 18:00:01.050  3334  3334 F DEBUG   : *** *** *** *** *** *** *** ***",
            "12-24 18:00:01.051  3334  3334 F DEBUG   : pid: 3333, tid: 3333, name: ainoss.arruler  >>> app.plainoss.arruler <<<",
        ])
        self.assertEqual(len(smoke.find_crashes(native_log, "app.plainoss.arruler")), 1)

    def test_native_crash_resets_blocks_and_ignores_other_process_header(self):
        logcat = "\n".join([
            "12-24 18:00:01.000  4000  4000 F DEBUG   : *** *** *** *** *** *** *** ***",
            "12-24 18:00:01.001  4000  4000 F DEBUG   : pid: 100, tid: 100, name: other >>> com.example.other <<<",
            "12-24 18:00:01.002  4000  4000 F DEBUG   :     #00 pc 001 /data/app/app.plainoss.arruler/lib/arm64/libfoo.so",
            "12-24 18:00:02.000  4000  4000 F DEBUG   : *** *** *** *** *** *** *** ***",
            "12-24 18:00:02.001  4000  4000 F DEBUG   : pid: 200, tid: 200, name: arruler >>> app.plainoss.arruler <<<",
            "12-24 18:00:02.002  4000  4000 F DEBUG   : signal 11 (SIGSEGV)",
            "12-24 18:00:03.000  4000  4000 F libc    : Fatal signal 6 (SIGABRT)",
            "12-24 18:00:03.001  4000  4000 F DEBUG   : pid: 201, tid: 201, name: other >>> com.example.other <<<",
        ])
        findings = smoke.find_crashes(logcat, "app.plainoss.arruler")
        self.assertEqual(len(findings), 1)
        self.assertIn("pid: 200", findings[0])
        self.assertNotIn("com.example.other", findings[0])

    def test_handles_non_threadtime_fatal_exception(self):
        logcat = "\n".join([
            "FATAL EXCEPTION: main",
            "Process: app.plainoss.tuner, PID: 99",
            "java.lang.VerifyError: bad bytecode",
            "FATAL EXCEPTION: main",
            "Process: com.example.other, PID: 100",
            "java.lang.RuntimeException: mentions app.plainoss.tuner in message",
        ])
        findings = smoke.find_crashes(logcat, "app.plainoss.tuner")
        self.assertEqual(len(findings), 1)
        self.assertIn("VerifyError", findings[0])

    def test_resolve_launcher_and_am_start_validation(self):
        out = "priority=0 preferredOrder=0 match=0x108000\napp.plainoss.suntracker/.MainActivity\n"
        self.assertEqual(
            smoke.resolve_launcher_component(out, "app.plainoss.suntracker"),
            "app.plainoss.suntracker/.MainActivity",
        )
        with self.assertRaisesRegex(RuntimeError, "resolve launcher"):
            smoke.resolve_launcher_component("No activity found", "app.plainoss.suntracker")

        smoke.check_am_start_output("Starting: Intent\nStatus: ok\nTotalTime: 420\n")
        with self.assertRaisesRegex(RuntimeError, "Status: ok"):
            smoke.check_am_start_output("Starting: Intent\nStatus: timeout\n")
        with self.assertRaisesRegex(RuntimeError, "Status: ok"):
            smoke.check_am_start_output("Starting: Intent\nStatus: okayish\n")
        with self.assertRaisesRegex(RuntimeError, "Status: ok"):
            smoke.check_am_start_output("Starting: Intent\nStatus: ok\nStatus: timeout\n")
        with self.assertRaisesRegex(RuntimeError, "Status: ok"):
            smoke.check_am_start_output("Starting: Intent\nNotStatus: ok\n")
        with self.assertRaisesRegex(RuntimeError, "error"):
            smoke.check_am_start_output("Error: Activity class does not exist.\n")
        with self.assertRaisesRegex(RuntimeError, "error"):
            smoke.check_am_start_output("Error type 3\n")
        with self.assertRaisesRegex(RuntimeError, "error"):
            smoke.check_am_start_output("Status: ok\nError: Activity class does not exist.\n")
        with self.assertRaisesRegex(RuntimeError, "error"):
            smoke.check_am_start_output("Status: ok\nError type 3\n")
        with self.assertRaisesRegex(RuntimeError, "error"):
            smoke.check_am_start_output("Status: ok\nError type 2: unable to connect\n")

    def test_missing_apk_and_negative_wait(self):
        with self.assertRaises(FileNotFoundError):
            smoke.smoke_test(Path("/nonexistent/app.apk"), "app.plainoss.tuner", 0, "adb", False)
        with tempfile.NamedTemporaryFile(suffix=".apk") as tmp:
            with self.assertRaises(ValueError):
                smoke.smoke_test(Path(tmp.name), "app.plainoss.tuner", -1, "adb", False)

    def test_smoke_test_fails_when_process_dies_silently(self):
        class FakeResult:
            def __init__(self, returncode=0, stdout="", stderr=""):
                self.returncode = returncode
                self.stdout = stdout
                self.stderr = stderr

        responses = [
            FakeResult(0, "Success\n"),  # install
            FakeResult(0, "app.plainoss.tuner/.MainActivity\n"),  # resolve
            FakeResult(0, ""),  # logcat -c
            FakeResult(0, "Status: ok\nTotalTime: 100\n"),  # am start -W
            FakeResult(0, ""),  # logcat -d
            FakeResult(1, ""),  # pidof empty
        ]
        with tempfile.NamedTemporaryFile(suffix=".apk") as tmp:
            with patch.object(smoke.subprocess, "run", side_effect=responses) as mock_run:
                with self.assertRaisesRegex(RuntimeError, "not running"):
                    smoke.smoke_test(Path(tmp.name), "app.plainoss.tuner", 0, "adb", False)
            am_start_call = mock_run.call_args_list[3]
            self.assertEqual(
                am_start_call.args[0],
                ["adb", "shell", "am", "start", "-S", "-W", "-n", "app.plainoss.tuner/.MainActivity"],
            )
            self.assertEqual(am_start_call.kwargs.get("errors"), "replace")
            self.assertEqual(am_start_call.kwargs.get("timeout"), smoke.DEFAULT_ADB_TIMEOUT_SECONDS)

    def test_smoke_test_dumps_logcat_on_am_start_failure(self):
        class FakeResult:
            def __init__(self, returncode=0, stdout="", stderr=""):
                self.returncode = returncode
                self.stdout = stdout
                self.stderr = stderr

        crash_log = "\n".join([
            "12-24 18:00:01.000  4200  4200 E AndroidRuntime: FATAL EXCEPTION: main",
            "12-24 18:00:01.000  4200  4200 E AndroidRuntime: Process: app.plainoss.tuner, PID: 4200",
            "12-24 18:00:01.000  4200  4200 E AndroidRuntime: java.lang.RuntimeException: boom on launch",
        ])

        # Case 1: Status: timeout from check_am_start_output
        responses_timeout = [
            FakeResult(0, "Success\n"),
            FakeResult(0, "app.plainoss.tuner/.MainActivity\n"),
            FakeResult(0, ""),
            FakeResult(0, "Starting: Intent\nStatus: timeout\n"),
            FakeResult(0, crash_log),
        ]
        with tempfile.NamedTemporaryFile(suffix=".apk") as tmp:
            with patch.object(smoke.subprocess, "run", side_effect=responses_timeout) as mock_run:
                with self.assertRaisesRegex(RuntimeError, r"(?s)Status: ok.*boom on launch") as ctx:
                    smoke.smoke_test(Path(tmp.name), "app.plainoss.tuner", 0, "adb", False)
            self.assertIn("FATAL EXCEPTION", str(ctx.exception))
            logcat_call = mock_run.call_args_list[4]
            self.assertEqual(logcat_call.args[0], ["adb", "logcat", "-d", "-v", "threadtime"])
            self.assertEqual(logcat_call.kwargs.get("timeout"), smoke.LOGCAT_FALLBACK_TIMEOUT_SECONDS)

        # Case 2: non-zero exit from am start -S -W
        responses_exit = [
            FakeResult(0, "Success\n"),
            FakeResult(0, "app.plainoss.tuner/.MainActivity\n"),
            FakeResult(0, ""),
            FakeResult(1, "", "cmd: Can't find service: activity"),
            FakeResult(0, crash_log),
        ]
        with tempfile.NamedTemporaryFile(suffix=".apk") as tmp:
            with patch.object(smoke.subprocess, "run", side_effect=responses_exit):
                with self.assertRaisesRegex(RuntimeError, r"(?s)exit 1.*boom on launch"):
                    smoke.smoke_test(Path(tmp.name), "app.plainoss.tuner", 0, "adb", False)

        # Case 3: TimeoutExpired on am start -S -W
        responses_expired = [
            FakeResult(0, "Success\n"),
            FakeResult(0, "app.plainoss.tuner/.MainActivity\n"),
            FakeResult(0, ""),
            subprocess.TimeoutExpired(["adb", "shell", "am", "start"], smoke.DEFAULT_ADB_TIMEOUT_SECONDS),
            FakeResult(0, crash_log),
        ]
        with tempfile.NamedTemporaryFile(suffix=".apk") as tmp:
            with patch.object(smoke.subprocess, "run", side_effect=responses_expired):
                with self.assertRaisesRegex(RuntimeError, r"(?s)timed out.*boom on launch"):
                    smoke.smoke_test(Path(tmp.name), "app.plainoss.tuner", 0, "adb", False)

        # Case 4: best-effort logcat itself fails; original error is preserved
        responses_logcat_fail = [
            FakeResult(0, "Success\n"),
            FakeResult(0, "app.plainoss.tuner/.MainActivity\n"),
            FakeResult(0, ""),
            FakeResult(0, "Starting: Intent\nStatus: timeout\n"),
            FakeResult(1, "", "device offline"),
        ]
        with tempfile.NamedTemporaryFile(suffix=".apk") as tmp:
            with patch.object(smoke.subprocess, "run", side_effect=responses_logcat_fail):
                with self.assertRaisesRegex(RuntimeError, r"(?s)Status: ok.*failed to fetch logcat.*device offline"):
                    smoke.smoke_test(Path(tmp.name), "app.plainoss.tuner", 0, "adb", False)

        # Case 5: best-effort logcat raises TimeoutExpired; original error is preserved
        responses_logcat_exc = [
            FakeResult(0, "Success\n"),
            FakeResult(0, "app.plainoss.tuner/.MainActivity\n"),
            FakeResult(0, ""),
            FakeResult(0, "Starting: Intent\nStatus: ok\nError type 3\n"),
            subprocess.TimeoutExpired(["adb", "logcat"], smoke.LOGCAT_FALLBACK_TIMEOUT_SECONDS),
        ]
        with tempfile.NamedTemporaryFile(suffix=".apk") as tmp:
            with patch.object(smoke.subprocess, "run", side_effect=responses_logcat_exc):
                with self.assertRaisesRegex(RuntimeError, r"(?s)Error type 3.*failed to fetch logcat.*timed out"):
                    smoke.smoke_test(Path(tmp.name), "app.plainoss.tuner", 0, "adb", False)


if __name__ == "__main__":
    unittest.main()
