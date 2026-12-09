"""Tests for how the CLI turns options into bridge requests."""

import contextlib
import io
import os
import tempfile
import unittest
from unittest import mock

from bridge_test_client import cli
from bridge_test_client.protocol import BinaryIconFrame


def run(*argv):
    with contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
        return cli.main(list(argv))


@mock.patch.object(cli.BridgeClient, "connect", lambda self: None)
class TestCli(unittest.TestCase):

    def apps_args(self, *options):
        with mock.patch.object(cli.BridgeClient, "get_apps", return_value={"apps": []}) as get_apps:
            self.assertEqual(0, run("apps", *options))
        return get_apps.call_args.kwargs

    def test_apps_defaults_to_launchable_user_apps(self):
        for options in ([], ["--user-only"], ["--launchable-only"]):
            kwargs = self.apps_args(*options)
            self.assertFalse(kwargs["include_system"])
            self.assertFalse(kwargs["system_only"])
            self.assertTrue(kwargs["launchable_only"])

    def test_apps_system_only(self):
        self.assertTrue(self.apps_args("--system-only")["system_only"])

    def test_apps_include_system_is_not_system_only(self):
        kwargs = self.apps_args("--include-system")
        self.assertTrue(kwargs["include_system"])
        self.assertFalse(kwargs["system_only"])

    def test_apps_all_apps(self):
        self.assertFalse(self.apps_args("--all-apps")["launchable_only"])

    def test_apps_conflicting_options_are_rejected(self):
        with self.assertRaises(SystemExit):
            run("apps", "--user-only", "--system-only")

    def test_icon_creates_the_output_directory(self):
        icon = BinaryIconFrame("id", "image/png", 96, 96, "sha256:x", b"\x89PNG\r\n\x1a\n")
        with tempfile.TemporaryDirectory() as tmp:
            target = os.path.join(tmp, "new", "icon.png")
            with mock.patch.object(cli.BridgeClient, "get_icon", return_value=("binary", icon)):
                self.assertEqual(0, run("icon", "com.example", "--format", "png", "--output", target))
            self.assertTrue(os.path.isfile(target))


if __name__ == "__main__":
    unittest.main()
