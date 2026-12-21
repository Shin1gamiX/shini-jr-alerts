"""Private stdio MCP tool to send an alert to one configured Android installation."""

import argparse
import asyncio
import json
import os
import re
import stat
import sys
import uuid
from functools import partial
from pathlib import Path

import requests
from google.auth.exceptions import GoogleAuthError
from google.auth.transport.requests import Request
from google.oauth2.service_account import Credentials
from mcp.server.fastmcp import FastMCP
from mcp.types import ToolAnnotations

from send_alert import AlertImportance, InstallationId, SenderError, build_data, send, validate_token


TOKEN_URI = "https://oauth2.googleapis.com/token"
SCOPE = "https://www.googleapis.com/auth/firebase.messaging"

mcp = FastMCP("Shini Jr Alerts", log_level="WARNING")


def firebase_project() -> str:
    project = os.environ.get("SHINI_FIREBASE_PROJECT", "")
    if not re.fullmatch(r"[a-z][a-z0-9-]{4,28}[a-z0-9]", project):
        raise SenderError("Set SHINI_FIREBASE_PROJECT to your Firebase project ID.")
    return project


def read_secret(name: str, max_bytes: int) -> str:
    directory = Path(os.environ.get("SHINI_SECRETS_DIR", ""))
    if not directory.is_absolute():
        raise SenderError("Set SHINI_SECRETS_DIR to the absolute path of your private credential directory.")
    path = directory / name
    try:
        parent = directory.lstat()
        item = path.lstat()
        if not stat.S_ISDIR(parent.st_mode) or not stat.S_ISREG(item.st_mode):
            raise ValueError
        if os.name == "posix" and any(
            entry.st_uid != os.geteuid() or entry.st_mode & 0o077 for entry in (parent, item)
        ):
            raise SenderError("Credential files and directory must be owned by and accessible only to the sender user.")
        with path.open("rb") as source:
            data = source.read(max_bytes + 1)
        if not data or len(data) > max_bytes:
            raise ValueError
        return data.decode("utf-8")
    except (OSError, ValueError):
        raise SenderError(f"Sender setup incomplete. Check the server's {name} file.") from None


def registered_device() -> InstallationId | str:
    directory = Path(os.environ.get("SHINI_SECRETS_DIR", ""))
    if not directory.is_absolute():
        raise SenderError("Set SHINI_SECRETS_DIR to the absolute path of your private credential directory.")
    try:
        (directory / "installation-id").lstat()
    except FileNotFoundError:
        # Only for a previous app version that has not opted into FID registration.
        return validate_token(read_secret("device-token", 8192), "Stored device token")
    except OSError:
        raise SenderError("Cannot check the device registration.") from None
    return InstallationId(read_secret("installation-id", 128).strip())


def sender_credentials(project: str) -> Credentials:
    raw = read_secret("service-account.json", 65536)
    try:
        info = json.loads(raw)
        if not isinstance(info, dict) or (
            info.get("type") != "service_account"
            or info.get("project_id") != project
            or info.get("token_uri") != TOKEN_URI
            or info.get("universe_domain", "googleapis.com") != "googleapis.com"
        ):
            raise ValueError
        fields = {}
        for key in ("private_key", "client_email", "token_uri", "project_id"):
            if not isinstance(info.get(key), str) or not info[key].strip():
                raise ValueError
            fields[key] = info[key]
        if not re.fullmatch(rf"[a-z0-9][a-z0-9-]*@{re.escape(project)}\.iam\.gserviceaccount\.com",
                            fields["client_email"]):
            raise ValueError
        if info.get("private_key_id"):
            if not isinstance(info["private_key_id"], str):
                raise ValueError
            fields["private_key_id"] = info["private_key_id"]
        return Credentials.from_service_account_info(fields, scopes=[SCOPE])
    except (ValueError, TypeError, GoogleAuthError):
        raise SenderError("Invalid service-account.json for the configured Firebase project.") from None


def oauth_token(credentials: Credentials) -> str:
    try:
        with requests.Session() as session:
            # A signed assertion is intended only for the fixed Google token endpoint.
            session.max_redirects = 0
            credentials.refresh(partial(Request(session=session), timeout=8))
        return validate_token(credentials.token or "", "Google access token")
    except (GoogleAuthError, requests.RequestException, ValueError):
        raise SenderError("Google authentication failed. Check the sender key and connectivity.") from None


def deliver(title: str, body: str, link: str | None, alert_id: str | None,
            importance: AlertImportance | None = None) -> str:
    alert_id = str(uuid.uuid4()) if alert_id is None else alert_id
    data = build_data(alert_id, title, body, link, importance)
    project = firebase_project()
    target = registered_device()
    access = oauth_token(sender_credentials(project))
    try:
        send(project, data, target, access)
    except SenderError as exc:
        # send() exposes only sanitized FCM errors. Preserve the ID for an uncertain retry.
        raise SenderError(f"Alert {alert_id}. {exc}") from None
    return f"FCM accepted alert {alert_id}. Phone delivery is unconfirmed."


@mcp.tool(
    annotations=ToolAnnotations(
        title="Send an alert to the configured Android device",
        readOnlyHint=False,
        destructiveHint=True,
        idempotentHint=False,
        openWorldHint=True,
    )
)
async def send_alert(
    title: str, body: str, link: str | None = None, alert_id: str | None = None,
    importance: AlertImportance | None = None,
) -> str:
    """Send one message, reminder or alert to the configured Android device via Firebase.

    Title and body are required (120 and 1000 characters maximum). An optional
    HTTPS link opens only upon a separate tap in the app. A new alert ID is
    generated by default. Reuse its ID when retrying an uncertain submission.
    The phone displays medium importance when you omit the level.
    Reserve urgent for time-critical events requiring immediate attention.
    An urgent alert can ring for up to 60 seconds even in silent mode.
    FCM discards undelivered urgent alerts after 2 minutes.
    """
    return await asyncio.to_thread(deliver, title, body, link, alert_id, importance)


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="Validate local secrets without network access.")
    if parser.parse_args(argv).check:
        try:
            project = firebase_project()
            registered_device()
            sender_credentials(project)
        except SenderError as exc:
            print(str(exc), file=sys.stderr)
            return 1
        print("Device registration and service-account file passed local checks.")
        return 0
    mcp.run(transport="stdio")
    return 0


if __name__ == "__main__":
    sys.exit(main())
