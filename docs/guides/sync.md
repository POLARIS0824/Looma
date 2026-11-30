# Sync with R2 or S3

Looma syncs a vault with a Cloudflare R2 bucket or any S3-compatible bucket. No Looma account or server is involved. This guide covers sync setup, Obsidian Remotely Save, and the S3 image host.

## Before you start

You need these items:

- A bucket on Cloudflare R2, AWS S3, MinIO, or another S3-compatible service.
- An access key and a secret key. Limit the key to read, write, and list in this bucket.
- The endpoint URL of the service, without the bucket name. For R2, the URL is `https://<account-id>.r2.cloudflarestorage.com`.

## Set up sync

1. Open **Settings** > **Vault sync**, then tap **Configure**.
2. Enter the **Endpoint**, **Region**, **Bucket**, **Access key**, and **Secret key**. For R2, enter `auto` as the region.
3. Optional: enter a **Remote prefix**, such as `notes/`, to keep the vault in one folder of the bucket.
4. Leave **Path style access** off for R2 and AWS S3. Turn it on for MinIO and most self-hosted servers.
5. Tap **Test** and wait for **Connection succeeded**.
6. Tap **Preview first sync**.

The preview lists the files to upload, the files to download, and the conflicts. The first sync deletes nothing. When a file differs on both sides, Looma keeps both versions and saves one as a conflict copy.

7. Tap **Start sync**.

After the first sync, tap **Sync now** whenever you want to sync. The sync runs as a WorkManager job, so it continues if you leave the app.

## Sync with Obsidian on a computer

1. In Obsidian, install the **Remotely Save** community plugin.
2. Choose **S3 or compatible** and enter the same endpoint, region, bucket, and keys.
3. Use the same remote prefix as Looma.
4. Turn off encryption in Remotely Save. Looma reads only unencrypted files.

Looma never syncs `.looma/` or `.obsidian/`. Each device keeps its own app settings.

## Fix a sync error

| Message | Fix |
|---|---|
| Authentication failed | Check the access key, the secret key, and the bucket permissions. |
| Bucket not found | Check the bucket name, the region, and the endpoint. |
| Device clock differs from the server | Turn on automatic date and time on the phone. |
| Could not reach the remote bucket | Check the network and the endpoint URL. |
| Finish or abandon the pending move | Open Home and finish or cancel the move that is in progress. |

Conflict copies appear in the vault as `<name> (conflicted copy yyyy-MM-dd HHmmss).md`. Merge the text into one file, then delete the copy.

## Upload images to S3

By default, Looma saves an inserted image next to your notes and links it with `![[image.png]]`. To store images in a bucket instead, use the S3 image host.

1. Open **Settings** > **S3 image bed**.
2. Enter the **Endpoint**, **Region**, **Bucket**, **Access key**, **Secret key**, **Path prefix**, and **Public URL**. The public URL is the address that readers use to load the image.
3. Turn on **Public read ACL** only if your bucket needs `x-amz-acl: public-read`. Leave it off for R2 public buckets.
4. Under **Image upload destination**, choose **Image bed**.
5. In a note, tap the image button on the toolbar and pick a photo.

Looma compresses the image, names it with the first 16 characters of its SHA-256 hash, uploads it, and inserts a Markdown link with the public URL. Images can be up to 12 MiB.

## Security

The Android Keystore encrypts the S3 keys with AES-256-GCM. Use an `https://` endpoint. Debug builds also allow HTTP to `10.0.2.2` and `localhost` for a local MinIO test server.
