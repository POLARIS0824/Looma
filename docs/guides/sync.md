# Sync with R2 or S3 (Legacy)

> [!NOTE]
> **Legacy feature (v0.2.0 to v0.3.0).** Two-way S3/R2 **Vault sync** shipped in earlier releases and is omitted from the current streamlined release of Looma. This guide is preserved for users running v0.2.0 to v0.3.0 and for historical reference. The **S3 image bed** in [Upload images to S3](#upload-images-to-s3) remains active in the current release.

This guide covers configuring the active **S3 image bed**, along with legacy two-way vault sync and Obsidian Remotely Save setup for v0.2.0 to v0.3.0.

## Upload images to S3

This feature is active in the current release. By default, Looma saves an inserted image next to your notes and links it with `![[image.png]]`. To store images in an S3-compatible bucket instead, configure the S3 image bed.

1. Open **Settings** > **S3 image bed**.
2. Tap **Configure S3** and enter **Endpoint**, **Region**, **Bucket**, **Access key**, **Secret key**, **Path prefix**, and **Public URL**. For Cloudflare R2, set **Region** to `auto`. The public URL is the base address readers use to load the image.
3. Leave **Path style access** off for R2 and AWS S3. Turn it on for MinIO and most self-hosted servers.
4. Turn on **Public read ACL** only if your bucket requires `x-amz-acl: public-read`. Leave it off for R2 public buckets.
5. Under **Upload options**, choose the S3 image bed destination.
6. In a note, tap the image button on the toolbar and pick a photo.

Looma compresses the image, names it with the first 16 hex characters of its SHA-256 hash, uploads it, and inserts a Markdown link to the public URL. Images can be up to 12 MiB.

## Security

The Android Keystore encrypts S3 credentials with AES-256-GCM. Use an `https://` endpoint. Debug builds also allow HTTP to `10.0.2.2` and `localhost` for a local MinIO test server.

## Two-way vault sync (Legacy, v0.2.0 to v0.3.0)

The sections below apply only to v0.2.0 to v0.3.0 releases that include **Vault sync**.

### Before you start

You need these items:

- A bucket on Cloudflare R2, AWS S3, MinIO, or another S3-compatible service.
- An access key and a secret key limited to read, write, and list in that bucket.
- The endpoint URL of the service without the bucket name. For R2, the URL is `https://<account-id>.r2.cloudflarestorage.com`.

### Set up sync

1. Open **Settings** > **Vault sync**, then tap **Configure**.
2. Enter **Endpoint**, **Region**, **Bucket**, **Access key**, and **Secret key**. For R2, enter `auto` as the region.
3. Optional. Enter a **Remote prefix**, such as `notes/`, to keep the vault inside one folder of the bucket.
4. Leave **Path style access** off for R2 and AWS S3. Turn it on for MinIO and most self-hosted servers.
5. Tap **Test** and wait for **Connection succeeded**.
6. Tap **Preview first sync**.

The preview lists the files to upload, the files to download, and the conflicts. The first sync deletes nothing. When a file differs on both sides, Looma keeps both versions and saves one as a conflict copy.

7. Tap **Start sync**.

After the first sync, tap **Sync now** whenever you want to sync. Sync runs as a WorkManager job, so it continues if you leave the app.

### Sync with Obsidian on a computer

1. In Obsidian, install the **Remotely Save** community plugin.
2. Choose **S3 or compatible** and enter the same endpoint, region, bucket, and keys.
3. Use the same remote prefix as Looma.
4. Turn off encryption in Remotely Save. Looma reads only unencrypted files.

Looma never syncs `.looma/` or `.obsidian/`. Each device keeps its own app settings.

### Fix a sync error

| Message | Fix |
|---|---|
| Authentication failed | Check the access key, the secret key, and the bucket permissions. |
| Bucket not found | Check the bucket name, the region, and the endpoint. |
| Device clock differs from the server | Turn on automatic date and time on the phone. |
| Could not reach the remote bucket | Check the network and the endpoint URL. |
| Finish or abandon the pending move | Open Home and finish or cancel the move that is in progress. |

Conflict copies appear in the vault as `<name> (conflicted copy yyyy-MM-dd HHmmss).md`. Merge the text into one file, then delete the copy.
