# Sending from your own code

A scheduled job, monitoring service or other trusted sender can use the [Python CLI](../README.md#send-an-alert) or the [FCM HTTP v1 API](https://firebase.google.com/docs/cloud-messaging/send/v1-api). The app has no inbound web server. The flow is the same for a reminder, a status report or an urgent alert.

## Example request body

Send a **data-only** message to one registered Firebase installation ID (FID). Use the value from **Setup → Copy installation ID** in `message.fid`. Authorize the HTTP request with an OAuth access token on the sender for the Firebase project that owns the app. Keep both values out of source control and logs.

```json
{
  "message": {
    "fid": "<registered-installation-id>",
    "android": { "priority": "HIGH" },
    "data": {
      "id": "garden-2026-06-15-01",
      "title": "Garden",
      "body": "The soil sensor is dry. Check the basil.",
      "importance": "low",
      "link": "https://example.org/garden"
    }
  }
}
```

For a [migration from registration tokens](https://firebase.google.com/docs/cloud-messaging/migrate/tokens-to-fids), update every sender before registering the new app. Continue to target unmigrated installations with `message.token`. Once FID registration succeeds, the old token stops working. Switch to `message.fid` immediately. Send exactly one target field per request.

Omit the `notification` block. Android can [handle those messages differently in the background](https://firebase.google.com/docs/cloud-messaging/android/receive-messages), bypassing the app's normal storage and display path.

All values inside `data` are strings. The bundled sender limits the keys and values together to 4,096 UTF-8 bytes. Emoji and other multi-byte characters can reach that limit before the field limits below.

| Field | Rules |
| --- | --- |
| `id` | Required. 1–128 ASCII letters, digits, periods, underscores or hyphens. The sender generates a UUID when omitted from the command. |
| `title` | Required. 1–120 Unicode code points after trimming. |
| `body` | Required. 1–1,000 Unicode code points after trimming. |
| `importance` | Optional. `info`, `low`, `medium`, `high` or `urgent`. The app uses `medium` when absent or unknown. |
| `link` | Optional. An HTTPS URL up to 2,048 characters with a host and no embedded credentials. Omit the field for an alert without a link. |

**Transport and display are independent.** The bundled sender requests [high-priority FCM transport](https://firebase.google.com/docs/cloud-messaging/android-message-priority) for visible alerts. The `importance` field picks one of five Android notification channels. For example, the gardening alert above requests prompt transport and uses the silent Low channel. When writing a custom sender, use normal transport for non-urgent updates that can wait.

For an [Urgent alarm](../README.md#urgent-alarms), use `"importance": "urgent"` inside `data` and `"android": {"priority": "HIGH", "ttl": "120s"}` inside `message`. The bundled sender sets both automatically for Urgent. Each new Urgent replaces the previous ringing alarm. The phone only attempts to ring for high-priority deliveries with an FCM send time less than two minutes old and no more than 30 seconds ahead of its clock. A missed deadline, a missing timestamp or an FCM priority downgrade can leave a visual alert without the alarm. Keep automatic time enabled.

## Delivery and retries

- Generate a new ID for each distinct event. If the connection drops before you get a receipt, retry the same message with the same `--id`. The app ignores a repeated ID while that row remains in its 100-entry history. An old ID can be accepted again after eviction.
- The app validates each message, saves it, then posts a notification if permitted. A disabled channel can leave an entry in **Recent alerts** without showing a notification. A notification tap opens details. A separate **Open HTTPS link** action opens the URL.
- FCM can delay or drop messages. Use another reliable delivery path for safety-critical events. Send only content you are comfortable passing through Firebase and showing on a phone's lock screen.

## Troubleshooting

| Symptom | Check |
| --- | --- |
| Setup says Firebase is unconfigured | Install the push APK. Check the client file path and use `-PwithPush=true` for the build. |
| No matching client for the package | Confirm the Android application ID exactly matches the app registered in Firebase. Get a fresh Android client file after correcting it. |
| The installation ID cannot be copied | Wait for registration to finish in Setup. Check connectivity and Google Play services, then try again. |
| HTTP 401 or 403 | Refresh sender credentials and verify the FCM API, project ID and sender permissions. |
| HTTP 400 or 404 | Check the payload, project and target field. For `UNREGISTERED`, stop retrying the stale target. Confirm registration in Setup and update every sender with the current installation ID. |
| Accepted but absent from the timeline | Open the push build once after installation or a force stop. Verify the installation ID, network, unique message ID and data-only format. Check device background restrictions. |
| Saved but silent | Check the app permission, the specific channel, Do Not Disturb and lock-screen visibility. Try a local test at the same level. |

When reporting a problem, include the build variant, Android version and redacted error. Leave out installation IDs, tokens, keys, private messages and Firebase configuration files.

[Back to setup](../README.md)
