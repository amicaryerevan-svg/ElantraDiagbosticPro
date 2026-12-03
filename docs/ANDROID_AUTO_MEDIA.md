# Android Auto media integration

## Local audio library

The app exposes phone-stored music through Media3 `MediaLibraryService` and `MediaLibrarySession`. Android Auto renders its own driver-optimized browsing and playback interface; the phone Activity is not projected onto the car display.

Version 1.19 keeps the version 1.18 artist folders and runs MediaStore-backed browse and playback-resolution queries on a dedicated single-thread worker. The MediaLibraryService callbacks return pending futures instead of doing provider I/O on the player/application callback thread. The worker is closed with the service; queued work is allowed to finish so pending futures are not abandoned.

Version 1.20 observes the MediaStore audio collection while the media service is running. Version 1.21 adds an **Альбомы** root folder. Version 1.22 adds album-cover artwork to album folders and the currently selected playback item on Android 10 (API 29) and newer. Covers are loaded on the existing media-library worker with `ContentResolver.loadThumbnail`, encoded as bounded JPEG metadata, and kept in a small in-memory LRU cache that is invalidated when MediaStore reports audio changes. If the provider has no artwork, permission is unavailable, or the device runs Android 9 or older, the item remains playable without a cover; the deprecated `ALBUM_ART` filesystem path is not used. Album folders use the MediaStore album row ID as their stable browse ID, and each track carries that ID in Media3 metadata extras so opening an album returns only its tracks. The service refreshes the album category and up to 64 recently opened album folders when audio changes. Bursts of provider notifications are coalesced for 600 ms, then the service calls Media3 `notifyChildrenChanged` only for browsers subscribed to the affected folders: **Все композиции**, **Исполнители**, and up to 64 recently opened artist folders. The observer and pending refresh callback are removed when the service is destroyed; there is no periodic polling.

When the user grants or re-confirms the audio-library permission in the phone Activity, it sends a package-scoped, non-exported service event so an already-running Android Auto media browser can refresh. If the service is not running, the next browser request reads the current permission and MediaStore contents. The app still requests only audio-library access and does not modify or delete media files.

Version 1.18 organizes the local library into two root folders:

- **Все композиции** — the existing flat, title-sorted list of local audio files.
- **Исполнители** — a case-insensitively sorted list of artist folders. Opening an artist shows only that artist's available tracks.
- **Альбомы** — a case-insensitively sorted list of album folders. Opening an album shows the tracks that share its MediaStore album ID. Tracks without album metadata are grouped under **Без альбома**.

Artist folder IDs are URL-encoded and stable for the artist name, including names containing spaces, punctuation or non-Latin characters. Missing or revoked audio permission returns an empty library instead of crashing the service. The existing `onAddMediaItems` resolver still checks playback requests against current MediaStore items, so folder IDs, unknown IDs and removed files are not sent to ExoPlayer as tracks.

The service requires the user to grant Android's audio-library permission. If permission is revoked or a file is removed, the library may be empty or a previously browsed item may no longer play.


Version 1.23 aligns child retrieval with the Android for Cars media-browser contract: Android Auto and AAOS do not support pagination, so `onGetChildren` returns the complete child list and ignores the callback's `page` and `pageSize` arguments. Do not split a category across pages; keep each browsable level appropriately concise for in-car use.

## YouTube Music

Elantra Diagnostic Pro does not extract, proxy, or stream YouTube content. Use the official YouTube Music app and its own Android Auto integration for that service. This project only exposes music files stored on the phone.

## Safety and platform limits

- No video playback is exposed through this Android Auto media service.
- Do not use the phone Activity or read diagnostic reports while driving.
- Android Auto decides the in-car media UI and available controls; this app cannot force unsupported content or bypass host restrictions.
- A successful build verifies packaging and unit tests, but actual browsing/playback must still be tested with Android Auto and a compatible head unit.
