# Basic Browser

An independent Android browser starter project (Kotlin + Android WebView).

## Included in this first build
- Four compact control rows and a tab strip with New / Close this / Close all.
- Mobile and desktop user-agent modes, Mac/Windows/iPhone/iPad presets, and custom user agent.
- Wide viewport + overview scaling for desktop-style pages.
- Built-in WebView pinch zoom and text zoom (50%–200%).
- Bookmarks, share current page, open shared HTTP(S) links and text.\n- Save current page as HTML, plain text (.txt), MHTML web archive (Save As folder picker), or PDF (Android print/save flow).
- Multi-file website upload chooser via WebChromeClient.
- Android DownloadManager integration with editable filename, background downloads and downloaded/total size where the server provides a content length.
- Tab URL/session restoration after app recreation.
- GitHub Actions workflow for all branches and manual runs; JDK 17 and APK artifact.

## Build
Open this folder in Android Studio with JDK 17, or run:

    gradle --no-daemon assembleDebug

The generated APK is at `app/build/outputs/apk/debug/app-debug.apk`.

## Important implementation notes
- WebView is not a full desktop browser engine. Desktop mode changes the user-agent and viewport configuration; some websites may still serve mobile layouts or require browser capabilities unavailable in Android WebView.
- Google sign-in and other identity providers may restrict embedded WebViews. Use the provider's supported sign-in flow where required; this app does not bypass security checks.
- Web upload is selected by the website's own upload control. The File button opens Android's multi-file picker as a helper, but cannot force a website to accept files outside its form.
- Native DownloadManager continues downloads after the browser UI closes and exposes notifications. It cannot keep a download running while the device is powered off or has no network.
- The first version uses Android's public Downloads directory. A full SAF folder picker / per-download custom directory and a richer in-app task manager are follow-up implementation items.
- Built-in WebView pinch zoom is enabled. Actual minimum scale depends on page viewport metadata; a universal exact 50% pinch floor is not guaranteed by WebView.
- Tabs restore their last URLs; authenticated sessions depend on site cookies and may expire normally.
\n- Hourly random-color button light show: at the start of each local clock hour, visible browser action buttons cycle through random bright colors for 3 seconds, then return to the normal orange theme. Runs while the browser activity is in the foreground.\n