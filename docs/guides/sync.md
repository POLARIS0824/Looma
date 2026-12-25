English · [简体中文](sync.zh-CN.md)

# Sync with R2 or S3

This guide shows how to set up two-way **Vault sync** with Cloudflare R2 or an S3-compatible bucket, pair it with Obsidian Remotely Save, and configure the **S3 image bed**.

## Before you start

You need these items:

- A bucket on Cloudflare R2, AWS S3, MinIO, or another S3-compatible service.
- An access key and a secret key with list, read, write, and delete permissions for that bucket.
- The endpoint URL of the service without the bucket name. For R2, the URL is `https://<account-id>.r2.cloudflarestorage.com`.

## Set up vault sync

1. Open **Settings** > **Vault sync**, then tap **Configure**.
2. Enter **Endpoint**, **Region**, **Bucket**, **Access key**, and **Secret key**. For R2, enter `auto` as the region.
3. Optional. Enter a **Remote prefix**, such as `vault/`, to keep the vault inside one folder of the bucket.
4. Leave **Path style access** off for standard AWS S3 and Cloudflare R2 virtual-hosted endpoints. Turn it on for Cloudflare R2 jurisdiction endpoints, MinIO, and self-hosted servers that require `endpoint/bucket/key` URLs.
5. Tap **Test** and wait for **Connection succeeded**. Looma checks list, upload, and delete permissions with a probe object.
6. Tap **Save**, then tap **Preview first sync**.

The preview lists the files to upload, the files to download, and the conflicts. The first sync deletes nothing. When a file differs on both sides, Looma keeps both versions and saves your local version as a conflict copy.

7. Tap **Start sync**.

| First sync preview | Sync status |
|:---:|:---:|
| <img src="../assets/screenshots/sync-preview.png" width="240" alt="First sync preview listing 14 files to upload"> | <img src="../assets/screenshots/sync.png" width="240" alt="Vault sync status after syncing 14 files with zero conflicts"> |

After the first sync, tap **Sync now** whenever you want to sync. Sync runs as a WorkManager job with a foreground notification, so it continues if you leave the app. Files larger than 100 MiB are skipped (`SyncFileFilter.MAX_SYNC_FILE_BYTES`). If a note is deleted on the remote bucket, Looma moves your unchanged local `.md` copy to `.looma/trash/` so you can restore it.

## Sync with Obsidian on a computer

1. In Obsidian, install the **Remotely Save** community plugin.
2. Choose **S3 or compatible** and enter the same endpoint, region, bucket, and keys.
3. Use the same remote prefix as Looma.
4. Turn off encryption in Remotely Save. Looma reads only unencrypted files.

Looma never syncs `.looma/` or `.obsidian/`. Each device keeps its own app settings.

## Upload images to S3

By default, Looma saves an inserted image next to your notes and links it with `![[image.png]]`. To store images in an S3-compatible bucket instead, configure the S3 image bed.

You can use the same bucket for both **Vault sync** and the **S3 image bed** by setting non-overlapping prefixes, such as `vault/` for sync and `images/` for the image bed.

1. Open **Settings** > **S3 image bed**.
2. Tap **Configure S3** and enter **Endpoint**, **Region**, **Bucket**, **Access key**, **Secret key**, **Path prefix**, and **Public URL**. For Cloudflare R2, set **Region** to `auto`. The public URL is the base address readers use to load the image (for example, a custom domain or an enabled `r2.dev` public domain).
3. Leave **Path style access** off for standard AWS S3 and Cloudflare R2 virtual-hosted endpoints. Turn it on for R2 jurisdiction endpoints, MinIO, and self-hosted servers.
4. Turn on **Public read ACL** only if your bucket requires `x-amz-acl: public-read`. Leave it off for R2 public buckets.
5. Under **Image upload destination**, choose **Image bed**.
6. In a note, tap the image button on the toolbar and pick a photo.

Looma names the image with the first 16 hex characters of its SHA-256 hash, uploads it, and inserts a Markdown link to the public URL. Images can be up to 12 MiB.

## Security and compatibility

- The Android Keystore encrypts vault sync and S3 image bed credentials with AES-256-GCM under separate keys.
- Use an `https://` endpoint. Debug builds also allow HTTP to `10.0.2.2` and `localhost` for a local MinIO test server.
- Looma sends `Accept-Encoding: identity` on object metadata and conditional delete requests and normalizes RFC 9110 weak ETag prefixes (`W/"..."`), so Cloudflare R2 edge compression does not break conditional deletes.

## Fix a sync error

| Message | Fix |
|---|---|
| Authentication failed | Check the access key, the secret key, and the bucket permissions. |
| Bucket not found | Check the bucket name, the region, and the endpoint. |
| Device clock differs from the server | Turn on automatic date and time on the phone. |
| Could not reach the remote bucket | Check the network and the endpoint URL. |
| Finish or abandon the pending move | Open Home and finish or cancel the move that is in progress. |

Conflict copies appear in the vault as `<name> (conflicted copy yyyy-MM-dd HHmmss).md`. Merge the text into one file, then delete the copy.
