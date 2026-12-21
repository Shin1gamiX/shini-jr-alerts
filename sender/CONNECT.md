# Connect a trusted MCP client

The optional connector exposes one tool, `send_alert`, over standard input and output (stdio). The client launches it locally. No listening port, public endpoint or tunnel is required. Anyone with access to this tool can send to the single configured phone.

Start with the [push build and manual test](../README.md#enable-push). If you only need a command-line sender, the [standard-library script](../README.md#send-an-alert) works on its own.

## Prepare the sender

Use Python 3.12+ on the machine that runs the client. From the repository root, create a virtual environment and install the optional dependencies.

```sh
python -m venv .venv
# macOS or Linux
.venv/bin/python -m pip install -r sender/requirements-connector.txt
```

On Windows the interpreter is `.venv\Scripts\python.exe`. Run `.\.venv\Scripts\python.exe -m pip install -r sender/requirements-connector.txt` after creating the environment.

1. Choose a dedicated service account in your Firebase project with permission to send FCM messages (`cloudmessaging.messages.create`). See [Firebase HTTP v1 authorization](https://firebase.google.com/docs/cloud-messaging/auth-server). The connector requires a Google-issued service-account key. If your organization disallows long-lived keys, use the manual sender with short-lived OAuth credentials.
2. Create a private directory **outside the checkout**. Save the account key as `service-account.json` and the phone's Firebase installation ID as one line in `installation-id`. Keep them out of the APK, prompts, MCP configuration, shell history and Git.
3. On Linux and macOS, make the sender user the owner of the directory and both files. Use mode `0700` for the directory and `0600` for the files. On Windows, restrict the directory and files to the sender account using NTFS permissions. Use ordinary files and a directory directly accessible to the process.
4. Set `SHINI_FIREBASE_PROJECT` to the project ID and `SHINI_SECRETS_DIR` to the absolute path of the private directory in your terminal. Using the virtual environment's Python, run `python -B sender/connector.py --check`. This checks local files and parses the key offline. It cannot verify delivery or IAM permissions.

## Configure the client

For clients that accept `mcpServers` JSON, adapt this example with absolute paths and your own project ID. For clients with a setup form, use the same command, arguments and environment variables.

```json
{
  "mcpServers": {
    "alerts": {
      "command": "/path/to/repository/.venv/bin/python",
      "args": ["-B", "/path/to/repository/sender/connector.py"],
      "env": {
        "SHINI_FIREBASE_PROJECT": "example-alerts",
        "SHINI_SECRETS_DIR": "/path/to/private/alert-secrets"
      }
    }
  }
}
```

Restrict client access to trusted users. Discover `send_alert` and invoke it once with this sample input.

```json
{"title":"Test alert","body":"Sent from my MCP client","importance":"low"}
```

Only `title` and `body` are required. Optional inputs are `link` (HTTPS), `importance` (`info`, `low`, `medium`, `high` or `urgent`) and `alert_id` for retries. The caller cannot select a recipient. After a key or ID change, atomically replace the relevant file. The connector rereads both files on each send.

If migrating, install the new sender before registering the phone. While `installation-id` is absent, the sender supports a previous `device-token` file. After successful FID registration that token stops working. Save the new ID promptly and verify a test message. An invalid ID will fail closed. For a container, mount the private directory read-only so an atomic file replacement is immediately visible.

Reserve `urgent` for time-critical messages. On version 0.4.0 or later it can [ring in Silent mode](../README.md#urgent-alarms) for up to 60 seconds. Set explicit conditions for its use in any automation. The default remains `medium`.

Match the returned ID with the alert on the phone. See [message rules and troubleshooting](../docs/messages.md) if it does not arrive.

## Offline tests

From the repository root, use the virtual environment's Python to run `python -B -m unittest discover -s sender -v`. The suite uses synthetic credentials and mocked HTTP responses. The connector tests are skipped when the optional packages are absent.
