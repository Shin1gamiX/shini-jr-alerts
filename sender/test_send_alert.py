"""Offline contract checks. Run with python -B -m unittest discover -s sender."""

import io
import json
import os
import unittest
from contextlib import redirect_stderr, redirect_stdout
from unittest.mock import patch
from urllib.error import HTTPError
from uuid import UUID

import send_alert as sender


ARGS = ["--project", "test-project", "--title", " Sample ", "--body", " Body "]


class SenderTests(unittest.TestCase):
    def test_dry_run_never_accesses_credentials_or_network(self):
        output = io.StringIO()
        with (patch.object(sender, "access_token") as oauth,
              patch.object(sender, "device_target") as target,
              patch.object(sender.request, "build_opener") as network,
              redirect_stdout(output)):
            self.assertEqual(sender.main(ARGS + ["--dry-run"]), 0)
        message = json.loads(output.getvalue())["message"]
        self.assertEqual(message["android"], {"priority": "HIGH"})
        self.assertIn("fid", message)
        self.assertNotIn("token", message)
        data = message["data"]
        self.assertEqual(UUID(data["id"]).version, 4)
        self.assertEqual(data["title"], "Sample")
        self.assertEqual(data["body"], "Body")
        self.assertNotIn("link", data)
        self.assertNotIn("importance", data)
        oauth.assert_not_called()
        target.assert_not_called()
        network.assert_not_called()

    def test_fid_target_and_legacy_token_are_mutually_exclusive(self):
        fid = "d" + "a" * 21
        with patch.dict(os.environ, {"SHINI_INSTALLATION_ID": fid}, clear=True):
            target = sender.device_target()
            self.assertNotIn(fid, repr(target))
            with self.assertRaises(sender.SenderError):
                sender.device_target(legacy=True)
            for level in sender.IMPORTANCE_LEVELS:
                data = sender.build_data("test", "T", "B", importance=level)
                item = sender.message(data, target)["message"]
                self.assertEqual(item["fid"], fid)
                self.assertNotIn("token", item)
                self.assertEqual(item["data"], data)
                self.assertEqual(item["android"].get("ttl"), "120s" if level == "urgent" else None)
            os.environ["SHINI_DEVICE_TOKEN"] = "old"
            with self.assertRaises(sender.SenderError):
                sender.device_target()
        with patch.dict(os.environ, {"SHINI_DEVICE_TOKEN": "old"}, clear=True):
            self.assertEqual(sender.device_target(), "old")

    def test_invalid_fid_never_falls_back_to_token_or_calls_firebase(self):
        with (patch.dict(os.environ, {"SHINI_INSTALLATION_ID": "invalid:secret"}, clear=True),
              patch.object(sender, "access_token") as auth,
              patch.object(sender, "send") as network,
              redirect_stderr(io.StringIO()) as errors):
            self.assertEqual(sender.main(ARGS), 1)
            self.assertNotIn("invalid:secret", errors.getvalue())
            auth.assert_not_called()
            network.assert_not_called()

    def test_manual_send_targets_exactly_one_fid(self):
        fid = "d" + "1" * 21
        with (patch.dict(os.environ, {"SHINI_INSTALLATION_ID": fid}, clear=True),
              patch.object(sender, "access_token", return_value="placeholder"),
              patch.object(sender.request, "build_opener") as factory,
              redirect_stdout(io.StringIO()) as out):
            post = factory.return_value.open
            post.return_value = io.BytesIO(b'{"name":"mock"}')
            self.assertEqual(sender.main(ARGS), 0)
            post.assert_called_once()
            item = json.loads(post.call_args.args[0].data)["message"]
            self.assertEqual(item["fid"], fid)
            self.assertNotIn("token", item)
            self.assertNotIn(fid, out.getvalue())

    def test_invalid_inputs(self):
        for values in [
            ("", "T", "B", None), ("a/b", "T", "B", None), ("alert", " ", "B", None),
            ("alert", "x" * 121, "B", None), ("alert", "T", "b" * 1001, None),
            ("alert", "T", "B", "http://example.org"), ("alert", "T", "B", "https:///path"),
            ("alert", "T", "B", "https://u@example.org"), ("alert", "T", "B", "https://example.org:90000"),
            ("alert", "T", "B", "https://example.org/" + "x" * 2048),
            ("alert", "T", "B", "https://example.org/white space"),
            ("alert", "T", "B", "https://example.org\\bad"),
        ]:
            with self.subTest(values=values), self.assertRaises(sender.SenderError):
                sender.build_data(*values)

    def test_fcm_utf8_budget_with_astral_characters(self):
        # 11 bytes for keys id/title/body, 5 for "alert", 4000 for the body.
        data = sender.build_data("alert", "x" * 80, "😀" * 1000)
        self.assertEqual(data["body"], "😀" * 1000)
        with self.assertRaises(sender.SenderError):
            sender.build_data("alert", "x" * 81, "😀" * 1000)
        # "importance" + "medium" costs 16 additional bytes.
        sender.build_data("alert", "x" * 64, "😀" * 1000, importance="medium")
        with self.assertRaises(sender.SenderError):
            sender.build_data("alert", "x" * 65, "😀" * 1000, importance="medium")

    def test_explicit_importance_in_cli_payload(self):
        for level in ("info", "low", "medium", "high", "urgent"):
            output = io.StringIO()
            with self.subTest(level=level), redirect_stdout(output):
                result = sender.main(ARGS + ["--id", "retry-1", "--importance", level, "--dry-run"])
                self.assertEqual(result, 0)
                message = json.loads(output.getvalue())["message"]
                self.assertEqual(message["data"]["importance"], level)
                self.assertEqual(message["data"]["id"], "retry-1")
                if level == "urgent":
                    self.assertEqual(message["android"], {"priority": "HIGH", "ttl": "120s"})
                else:
                    self.assertEqual(message["android"], {"priority": "HIGH"})

    def test_rejects_unknown_importance(self):
        for invalid in ("", "HIGH", " high ", "URGENT", " urgent ", "critical"):
            with self.subTest(invalid=invalid), self.assertRaises(sender.SenderError):
                sender.build_data("id", "T", "B", importance=invalid)

    def test_links_match_android_uri_syntax(self):
        for link in [
            "https://exa_mple.com/view", "https://example.com/{raw}", "https://example.com/%zz",
            "https://example.com/%", "https://δοκιμή.example/view", "https://example.com:0/view",
            "https://[::1]extra/view", "https://127.0.0.999/", "https://example.com/a[b]",
            "https://broken-.example/", "https://example.9host/", "https://example.com/#a#b",
        ]:
            with self.subTest(link=link), self.assertRaises(sender.SenderError):
                sender.build_data("id", "T", "B", link)
        for link in [
            "HTTPS://example.COM/δοκιμή?utm=a%20b#read", "https://example.com/%7Btext%7D",
            "https://127.0.0.1:443/view", "https://[2001:db8::1]:8443/view",
            "https://xn--hxajbheg2az3al.example/", "https://localhost/",
        ]:
            with self.subTest(link=link):
                self.assertEqual(sender.build_data("id", "T", "B", link)["link"], link)

    def test_one_data_message_to_one_token(self):
        data = sender.build_data("id-01", "Alert", "Details", "https://example.org/view")
        receipt = io.BytesIO(b'{"name":"projects/test-project/messages/mock-1"}')
        with patch.object(sender.request, "build_opener") as factory:
            opener = factory.return_value
            opener.open.return_value = receipt
            sender.send("test-project", data, "fake-device", "fake-oauth")
        self.assertEqual(opener.open.call_count, 1)
        req = opener.open.call_args.args[0]
        self.assertEqual(req.full_url, "https://fcm.googleapis.com/v1/projects/test-project/messages:send")
        self.assertEqual(req.get_method(), "POST")
        self.assertEqual(req.get_header("Authorization"), "Bearer fake-oauth")
        self.assertEqual(json.loads(req.data), {
            "message": {"token": "fake-device", "data": data, "android": {"priority": "HIGH"}},
        })
        self.assertIsNone(factory.call_args.args[0].redirect_request(None, None, 307, "", {}, "https://example.org"))

    def test_http_failure_does_not_disclose_secrets_or_retry(self):
        output, errors = io.StringIO(), io.StringIO()
        with (patch.object(sender, "access_token", return_value="fake-oauth"),
              patch.object(sender, "device_target", return_value="fake-device"),
              patch.object(sender.request, "build_opener") as factory,
              redirect_stdout(output), redirect_stderr(errors)):
            opener = factory.return_value
            opener.open.side_effect = HTTPError("https://example.org", 403, "fake-oauth",
                                                {}, io.BytesIO(b"fake-device"))
            self.assertEqual(sender.main(ARGS + ["--id", "retry-id"]), 1)
        self.assertEqual(opener.open.call_count, 1)
        self.assertIn("HTTP 403", errors.getvalue())
        self.assertIn("retry-id", output.getvalue())
        for secret in ("fake-device", "fake-oauth", "Sample", "Body"):
            self.assertNotIn(secret, errors.getvalue() + output.getvalue())

    def test_invalid_receipt_cannot_confirm_acceptance(self):
        with patch.object(sender.request, "build_opener") as factory:
            factory.return_value.open.return_value = io.BytesIO(b"{}")
            with self.assertRaises(sender.SenderError):
                sender.send("test-project", {"id": "test"}, "fake-device", "fake-oauth")
