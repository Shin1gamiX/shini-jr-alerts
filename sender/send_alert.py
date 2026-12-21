"""Send one Shini Jr alert to one Android installation using FCM HTTP v1."""

import argparse
import getpass
import http.client
import ipaddress
import json
import os
import re
import shutil
import subprocess
import sys
import uuid
import warnings
from dataclasses import dataclass, field
from typing import Literal, get_args
from urllib import error, parse, request


AlertImportance = Literal["info", "low", "medium", "high", "urgent"]
IMPORTANCE_LEVELS = get_args(AlertImportance)


class SenderError(Exception):
    """A message that can be printed without revealing credentials or alert content."""


def valid_https_link(value):
    if not 1 <= len(value) <= 2048 or any(c.isspace() or not c.isprintable() for c in value):
        return False
    if re.search(r'%(?![0-9A-Fa-f]{2})|[<>"{}|\\^`]', value):
        return False
    try:
        url = parse.urlsplit(value)
        if url.scheme != "https" or (url.port is not None and not 1 <= url.port <= 65535):
            return False
        # urlsplit is more permissive than Android's java.net.URI, especially for hosts.
        if not re.fullmatch(r"(?:\[[0-9a-fA-F:.]+\]|[A-Za-z0-9.-]+)(?::[0-9]{1,5})?", url.netloc):
            return False
        if any(c in "[]#" for c in url.path + url.query + url.fragment):
            return False
        if url.netloc.startswith("["):
            ipaddress.IPv6Address(url.hostname)
            return True
        if re.fullmatch(r"[0-9.]+", url.hostname):
            ipaddress.IPv4Address(url.hostname)
            return True
    except ValueError:
        return False
    host = url.hostname.removesuffix(".")
    labels = host.split(".")
    return (len(host) <= 253 and labels[-1][:1].isalpha()
            and all(re.fullmatch(r"[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?", label)
                    for label in labels))


def build_data(alert_id, title, body, link=None, importance: AlertImportance | None = None):
    if not re.fullmatch(r"[A-Za-z0-9._-]{1,128}", alert_id):
        raise SenderError("ID must be 1–128 ASCII letters, digits, periods, underscores or hyphens.")
    data = {"id": alert_id}
    for key, value, limit in (("title", title, 120), ("body", body, 1000)):
        value = value.strip()
        if not 1 <= len(value) <= limit:
            raise SenderError(f"{key.capitalize()} must contain 1–{limit} characters after trimming.")
        data[key] = value
    if link is not None:
        link = link.strip()
        if not valid_https_link(link):
            raise SenderError("Use an HTTPS URL up to 2048 characters with a valid host, escapes and no user information.")
        data["link"] = link
    if importance is not None:
        if importance not in IMPORTANCE_LEVELS:
            raise SenderError("Importance must be one of " + ", ".join(IMPORTANCE_LEVELS) + ".")
        data["importance"] = importance
    try:
        size = sum(len(key.encode("utf-8")) + len(value.encode("utf-8")) for key, value in data.items())
    except UnicodeEncodeError:
        raise SenderError("Payload must contain valid Unicode text.") from None
    if size > 4096:
        raise SenderError("FCM data keys and values exceed 4096 UTF-8 bytes.")
    return data


@dataclass(frozen=True)
class InstallationId:
    """An explicitly typed FCM target, distinct from legacy registration tokens."""

    value: str = field(repr=False)

    def __post_init__(self):
        if not re.fullmatch(r"[a-zA-Z0-9_-]{22}", self.value):
            raise SenderError("Invalid installation ID. Copy the full ID from the app's Setup screen.")


def device_target(legacy=False) -> InstallationId | str:
    fid = os.environ.get("SHINI_INSTALLATION_ID")
    token = os.environ.get("SHINI_DEVICE_TOKEN")
    if fid is not None and (token is not None or legacy):
        raise SenderError("Choose only one device target. Remove the unused environment variable.")
    if fid is not None:
        return InstallationId(fid.strip())
    if token is not None:
        return validate_token(token, "Legacy device token")
    if not sys.stdin.isatty():
        raise SenderError("Set SHINI_INSTALLATION_ID or run in a terminal for hidden entry.")
    try:
        with warnings.catch_warnings():
            warnings.simplefilter("error", getpass.GetPassWarning)
            label = "Legacy registration token" if legacy else "Firebase installation ID"
            value = getpass.getpass(f"{label} (hidden): ").strip()
    except (EOFError, OSError, getpass.GetPassWarning):
        raise SenderError("Hidden input is unavailable. Set SHINI_INSTALLATION_ID privately.") from None
    return validate_token(value, label) if legacy else InstallationId(value)


def validate_token(token, label):
    token = token.strip()
    if not token or not token.isascii() or not token.isprintable() or any(c.isspace() for c in token):
        raise SenderError(f"{label} is empty or contains invalid characters.")
    return token


def access_token():
    token = os.environ.get("SHINI_FCM_ACCESS_TOKEN")
    if token is None:
        gcloud = shutil.which("gcloud")
        if not gcloud:
            raise SenderError("Set SHINI_FCM_ACCESS_TOKEN or configure ADC with the Google Cloud CLI.")
        try:
            result = subprocess.run(
                [gcloud, "auth", "application-default", "print-access-token", "--quiet"],
                stdin=subprocess.DEVNULL, capture_output=True, timeout=30, check=False,
            )
        except (OSError, subprocess.TimeoutExpired):
            raise SenderError("Google Cloud CLI could not obtain a token. Check application-default credentials.") from None
        if result.returncode:
            raise SenderError("Google Cloud CLI authentication failed. Check application-default credentials.")
        try:
            token = result.stdout.decode("ascii")
        except UnicodeDecodeError:
            raise SenderError("Google Cloud CLI returned an invalid access token.") from None
    return validate_token(token, "OAuth access token")


class RejectRedirects(request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        # Never forward a bearer token or a registration token to a redirected host.
        return None


def message(data, target: InstallationId | str):
    android = {"priority": "HIGH"}
    if data.get("importance") == "urgent":
        # Bound how long FCM can hold a ringing alert for an offline phone.
        android["ttl"] = "120s"
    # Keep token targeting only for installations that have not migrated to FIDs.
    recipient = {"fid": target.value} if isinstance(target, InstallationId) else {
        "token": validate_token(target, "Legacy device token")
    }
    return {"message": {**recipient, "data": data, "android": android}}


def send(project, data, target, oauth):
    url = f"https://fcm.googleapis.com/v1/projects/{project}/messages:send"
    payload = json.dumps(message(data, target), ensure_ascii=False).encode("utf-8")
    req = request.Request(url, data=payload, method="POST", headers={
        "Authorization": f"Bearer {oauth}", "Content-Type": "application/json; charset=utf-8",
    })
    try:
        with request.build_opener(RejectRedirects()).open(req, timeout=20) as response:
            receipt = json.loads(response.read(65536))
    except error.HTTPError as exc:
        hints = {
            400: "Check the device target and payload.",
            401: "Refresh the OAuth access token.",
            403: "Check the API, sender role and target project.",
            404: "Check the project and update the sender with the current installation ID from Setup.",
            429: "Quota exceeded. Wait before retrying.",
        }
        exc.close()
        hint = hints.get(exc.code, "Check sender and service status before retrying.")
        raise SenderError(f"FCM returned HTTP {exc.code}. {hint}") from None
    except (OSError, http.client.HTTPException, ValueError):
        raise SenderError("FCM acceptance could not be confirmed. Check connectivity and reuse the same ID if retrying.") from None
    if not isinstance(receipt, dict) or not isinstance(receipt.get("name"), str) or not receipt["name"]:
        raise SenderError("FCM returned an unexpected receipt. Acceptance could not be confirmed.")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--project", required=True, help="Firebase project ID")
    parser.add_argument("--title", required=True)
    parser.add_argument("--body", required=True)
    parser.add_argument("--link", help="Optional HTTPS URL")
    parser.add_argument(
        "--importance", choices=IMPORTANCE_LEVELS,
        help="Defaults to medium. Reserve urgent for time-critical messages. It may ring for up to "
             "60 seconds even in silent mode and expires in the FCM queue after 2 minutes.",
    )
    parser.add_argument("--id", help="Alert ID. A new UUID is generated by default.")
    parser.add_argument("--legacy-token", action="store_true", help="Prompt for a pre-migration device token.")
    parser.add_argument("--dry-run", action="store_true", help="Preview a sample payload without loading credentials.")
    args = parser.parse_args(argv)
    try:
        if not re.fullmatch(r"[a-z][a-z0-9-]{4,28}[a-z0-9]", args.project):
            raise SenderError("Use the Firebase project ID (6–30 lowercase letters, digits and hyphens).")
        alert_id = args.id if args.id is not None else str(uuid.uuid4())
        data = build_data(alert_id, args.title, args.body, args.link, args.importance)
        if args.dry_run:
            example = "<device-token>" if args.legacy_token else InstallationId("c" + "0" * 21)
            print(json.dumps(message(data, example), indent=2))
            return 0
        target = device_target(args.legacy_token)
        oauth = access_token()
        print(f"Sending alert {alert_id}.", flush=True)
        send(args.project, data, target, oauth)
        print(f"FCM accepted alert {alert_id}. Confirm delivery on the phone.")
        return 0
    except SenderError as exc:
        print(str(exc), file=sys.stderr)
        return 1
    except KeyboardInterrupt:
        print("Interrupted.", file=sys.stderr)
        return 130


if __name__ == "__main__":
    sys.exit(main())
