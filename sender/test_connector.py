import asyncio
import base64
import io
import json
import os
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from importlib.metadata import PackageNotFoundError, version
from pathlib import Path
from unittest.mock import Mock, patch
from urllib.parse import parse_qs
from uuid import UUID

# Manual-sender test discovery also runs in a standard-library-only environment.
for dependency in ("mcp", "google-auth"):
    try:
        version(dependency)
    except PackageNotFoundError:
        raise unittest.SkipTest(f"Optional connector dependency {dependency} is not installed") from None

import connector
from google.auth.exceptions import RefreshError
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from send_alert import SenderError

PROJECT = "demo-alerts"


class ConnectorTests(unittest.TestCase):
    def setUp(self):
        config = patch.dict(os.environ, {"SHINI_FIREBASE_PROJECT": PROJECT, "SHINI_SECRETS_DIR": ""})
        config.start()
        self.addCleanup(config.stop)

    def test_reads_fixed_device_from_external_directory(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "device-token"
            path.write_text("test-device\n", encoding="ascii")
            path.chmod(0o600)
            with patch.dict(os.environ, {"SHINI_SECRETS_DIR": directory}):
                self.assertEqual(connector.registered_device(), "test-device")
                if os.name == "posix":
                    path.chmod(0o644)
                    with self.assertRaises(SenderError):
                        connector.registered_device()

    def test_installation_id_supersedes_legacy_token_and_rotates(self):
        with tempfile.TemporaryDirectory() as directory, patch.dict(os.environ, {"SHINI_SECRETS_DIR": directory}):
            root = Path(directory)
            (root / "device-token").write_text("legacy", encoding="ascii")
            (root / "device-token").chmod(0o600)
            for value in ("d" * 22, "f" * 22):
                new = root / "next"
                new.write_text(value + "\n", encoding="ascii")
                new.chmod(0o600)
                new.replace(root / "installation-id")
                self.assertEqual(connector.registered_device().value, value)
            (root / "installation-id").write_text("invalid", encoding="ascii")
            with self.assertRaises(SenderError):
                connector.registered_device()

    def test_project_and_directory_must_be_set(self):
        with patch.dict(os.environ, {"SHINI_FIREBASE_PROJECT": ""}), self.assertRaises(SenderError):
            connector.firebase_project()
        with self.assertRaises(SenderError):
            connector.registered_device()

    def test_tool_schema_and_annotations(self):
        tools = asyncio.run(connector.mcp.list_tools())
        self.assertEqual([tool.name for tool in tools], ["send_alert"])
        tool = tools[0]
        properties = tool.inputSchema["properties"]
        self.assertEqual(set(properties), {"title", "body", "link", "alert_id", "importance"})
        self.assertIn({"enum": ["info", "low", "medium", "high", "urgent"], "type": "string"},
                      properties["importance"]["anyOf"])
        self.assertIn("silent mode", tool.description)
        self.assertEqual(set(tool.inputSchema["required"]), {"title", "body"})
        self.assertFalse(tool.annotations.readOnlyHint)
        self.assertTrue(tool.annotations.destructiveHint)
        self.assertFalse(tool.annotations.idempotentHint)
        self.assertTrue(tool.annotations.openWorldHint)

    def test_one_fixed_recipient_and_sanitized_receipt(self):
        with (
            patch.object(connector, "registered_device", return_value="only-this-device"),
            patch.object(connector, "sender_credentials") as creds,
            patch.object(connector, "oauth_token", return_value="secret-bearer") as auth,
            patch.object(connector, "send") as fcm,
        ):
            result = asyncio.run(connector.send_alert("Private subject", "Private body"))
        auth.assert_called_once_with(creds.return_value)
        fcm.assert_called_once()
        project, data, target, token = fcm.call_args.args
        self.assertEqual((project, target, token), ("demo-alerts", "only-this-device", "secret-bearer"))
        self.assertEqual((data["title"], data["body"]), ("Private subject", "Private body"))
        self.assertNotIn("importance", data)
        self.assertEqual(str(UUID(data["id"])), data["id"])
        self.assertEqual(result, f"FCM accepted alert {data['id']}. Phone delivery is unconfirmed.")

    def test_tool_passes_display_importance_and_custom_id(self):
        with (
            patch.object(connector, "registered_device", return_value="registered"),
            patch.object(connector, "sender_credentials"),
            patch.object(connector, "oauth_token", return_value="fake"),
            patch.object(connector, "send") as fcm,
        ):
            for level in ("info", "low", "medium", "high"):
                with self.subTest(level=level):
                    asyncio.run(connector.send_alert("T", "B", alert_id="retry-1", importance=level))
                    data = fcm.call_args.args[1]
                    self.assertEqual(data, {"id": "retry-1", "title": "T", "body": "B", "importance": level})
            self.assertEqual(fcm.call_count, 4)

    def test_urgent_tool_sets_two_minute_expiry_on_fcm_request(self):
        with (
            patch.object(connector, "registered_device", return_value="registered"),
            patch.object(connector, "sender_credentials"),
            patch.object(connector, "oauth_token", return_value="fake"),
            patch("send_alert.request.build_opener") as factory,
        ):
            opener = factory.return_value
            opener.open.return_value = io.BytesIO(b'{"name":"test-receipt"}')
            asyncio.run(connector.send_alert("T", "B", alert_id="test-1", importance="urgent"))
        opener.open.assert_called_once()
        self.assertEqual(json.loads(opener.open.call_args.args[0].data)["message"], {
            "token": "registered",
            "data": {"id": "test-1", "title": "T", "body": "B", "importance": "urgent"},
            "android": {"priority": "HIGH", "ttl": "120s"},
        })

    def test_rejects_bad_payload_before_auth(self):
        with patch.object(connector, "registered_device") as target:
            with self.assertRaises(SenderError):
                connector.deliver("hello", "world", "http://example.org", "retry-1")
            with self.assertRaises(SenderError):
                connector.deliver("hello", "world", None, "retry-1", "HIGH")
        target.assert_not_called()

    def test_uncertain_send_reports_retry_id(self):
        with (
            patch.object(connector, "registered_device", return_value="registered"),
            patch.object(connector, "sender_credentials"),
            patch.object(connector, "oauth_token", return_value="secret"),
            patch.object(connector, "send", side_effect=SenderError("Acceptance could not be confirmed.")),
            self.assertRaisesRegex(SenderError, "Alert retry-42"),
        ):
            connector.deliver("test", "test", None, "retry-42")

    def test_fixed_issuer_project_and_scope(self):
        info = {
            "type": "service_account", "project_id": "demo-alerts", "token_uri": connector.TOKEN_URI,
            "private_key": "test-key", "client_email": "sender@demo-alerts.iam.gserviceaccount.com",
            "private_key_id": "key-id",
        }
        with (
            patch.object(connector, "read_secret", return_value=json.dumps(info)) as read,
            patch.object(connector.Credentials, "from_service_account_info") as factory,
        ):
            self.assertIs(connector.sender_credentials(PROJECT), factory.return_value)
        read.assert_called_once_with("service-account.json", 65536)
        fields, = factory.call_args.args
        self.assertEqual(fields["token_uri"], "https://oauth2.googleapis.com/token")
        self.assertEqual(factory.call_args.kwargs, {"scopes": ["https://www.googleapis.com/auth/firebase.messaging"]})
        for update in ({"project_id": "another-project"}, {"token_uri": "https://elsewhere.invalid/token"},
                       {"type": "authorized_user"}, {"universe_domain": "another.invalid"},
                       {"client_email": "sender@other-project.iam.gserviceaccount.com"}, {"private_key": None}):
            with (
                self.subTest(update=update),
                patch.object(connector, "read_secret", return_value=json.dumps(info | update)),
                patch.object(connector.Credentials, "from_service_account_info") as factory,
                self.assertRaisesRegex(SenderError, "^Invalid service-account.json"),
            ):
                connector.sender_credentials(PROJECT)
            factory.assert_not_called()

    def test_google_refresh_success_and_redacted_failure(self):
        credentials = Mock(token="minted")
        with patch.object(connector.requests, "Session") as sessions:
            self.assertEqual(connector.oauth_token(credentials), "minted")
            credentials.refresh.assert_called_once()
            self.assertEqual(sessions.return_value.__enter__.return_value.max_redirects, 0)
        credentials.refresh.side_effect = RefreshError("sensitive provider details")
        with self.assertRaisesRegex(SenderError, "^Google authentication failed") as raised:
            connector.oauth_token(credentials)
        self.assertNotIn("sensitive", str(raised.exception))

    def test_scoped_signed_assertion_with_in_memory_key_and_fake_google_response(self):
        private_key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        pem = private_key.private_bytes(
            serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption()
        ).decode()
        email = "sender@demo-alerts.iam.gserviceaccount.com"
        account = {"type": "service_account", "client_email": email, "private_key": pem,
                   "project_id": PROJECT, "token_uri": connector.TOKEN_URI}
        response = Mock(status_code=200, headers={}, content=b'{"access_token":"fake","expires_in":3600}')
        with (
            patch.object(connector, "read_secret", return_value=json.dumps(account)),
            patch.object(connector.requests.Session, "request", return_value=response) as http,
        ):
            self.assertEqual(connector.oauth_token(connector.sender_credentials(PROJECT)), "fake")
        http.assert_called_once()
        args = http.call_args.kwargs
        self.assertEqual(http.call_args.args, ("POST", connector.TOKEN_URI))
        self.assertEqual(args["timeout"], 8)
        signed = parse_qs(args["data"].decode())["assertion"][0]
        payload = signed.split(".")[1]
        claims = json.loads(base64.urlsafe_b64decode(payload + "=" * (-len(payload) % 4)))
        self.assertEqual((claims["iss"], claims["scope"], claims["aud"]), (email, connector.SCOPE, connector.TOKEN_URI))

    def test_offline_readiness_reports_missing_secrets_without_sending(self):
        with (
            patch.dict(os.environ, {"SHINI_SECRETS_DIR": str(Path.cwd())}),
            patch.object(connector, "read_secret", side_effect=SenderError("Check device-token.")),
            patch.object(connector, "oauth_token") as auth,
            patch.object(connector, "send") as fcm,
            redirect_stderr(io.StringIO()) as stderr,
        ):
            self.assertEqual(connector.main(["--check"]), 1)
        self.assertIn("device-token", stderr.getvalue())
        self.assertNotIn("sensitive", stderr.getvalue())
        auth.assert_not_called()
        fcm.assert_not_called()

    def test_successful_readiness_does_not_mint_or_send(self):
        with (
            patch.object(connector, "registered_device"),
            patch.object(connector, "sender_credentials"),
            patch.object(connector, "oauth_token") as auth,
            patch.object(connector, "send") as fcm,
            redirect_stdout(io.StringIO()),
        ):
            self.assertEqual(connector.main(["--check"]), 0)
        auth.assert_not_called()
        fcm.assert_not_called()

    def test_process_uses_only_stdio(self):
        with patch.object(connector.mcp, "run") as run:
            self.assertEqual(connector.main([]), 0)
        run.assert_called_once_with(transport="stdio")


if __name__ == "__main__":
    unittest.main()
