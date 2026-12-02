package com.sampmobile.launcher.download;

import android.content.Context;

import com.sampmobile.launcher.utils.GameDataImporter;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Downloads the GTA:SA game-data files.zip from MediaFire and streams it
 * straight into the app's external files directory via
 * {@link GameDataImporter#importFromStream}.
 *
 * MediaFire does not offer a permanent direct link for free accounts: the
 * actual download URL (https://downloadNNNN.mediafire.com/...) is generated
 * per request and can expire. So the direct link is resolved at runtime from
 * the file page's {@code downloadButton} anchor (the same approach download
 * managers use), then the zip is downloaded and extracted in one pass — no
 * 635 MB temp file is kept on the device.
 */
public final class MediafireDownloader {

    /** The MediaFire file page for files.zip (a landing page, not a direct link). */
    public static final String FILE_PAGE_URL =
            "https://www.mediafire.com/file/rhkel93l3frrgtn/files.zip/file";

    private static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Safari/537.36";

    private static final int CONNECT_TIMEOUT_MS = 20000;
    private static final int READ_TIMEOUT_MS = 30000;

    /** The download button on a MediaFire file page carries the real download URL. */
    private static final Pattern DOWNLOAD_BUTTON_PATTERN =
            Pattern.compile("id=\"downloadButton\"[^>]*href=\"([^\"]+)\"");

    /** Fallback: any download*.mediafire.com link found in the page HTML. */
    private static final Pattern DIRECT_LINK_PATTERN =
            Pattern.compile("https://download[0-9]*\\.mediafire\\.com/[A-Za-z0-9_\\-./%?=&]+");

    public interface Listener {
        void onStatus(String message);

        void onProgress(int percent, int extractedFiles, String currentPath);

        void onFinished(GameDataImporter.ImportResult result);

        void onError(String message);
    }

    private MediafireDownloader() {
    }

    /**
     * Fetches the MediaFire file page and extracts the temporary direct
     * download URL from it.
     */
    public static String resolveDirectLink() throws IOException {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(FILE_PAGE_URL).openConnection();
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setInstanceFollowRedirects(true);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("MediaFire page returned HTTP " + code);
            }
            String html = readAll(conn.getInputStream(), 2 * 1024 * 1024);

            Matcher button = DOWNLOAD_BUTTON_PATTERN.matcher(html);
            if (button.find()) {
                String href = button.group(1).replace("&amp;", "&");
                if (href.startsWith("http")) {
                    return href;
                }
                if (href.startsWith("//")) {
                    return "https:" + href;
                }
            }
            Matcher direct = DIRECT_LINK_PATTERN.matcher(html);
            if (direct.find()) {
                return direct.group(0);
            }
            throw new IOException("Could not find the download link on the MediaFire page");
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /**
     * Resolves the direct link, downloads files.zip and imports it into the
     * game's data directory. Must be called from a background thread.
     */
    public static void downloadAndImport(Context context, Listener listener, AtomicBoolean cancelled) {
        try {
            if (listener != null) {
                listener.onStatus("Resolving MediaFire download link…");
            }
            String directUrl = resolveDirectLink();
            if (listener != null) {
                listener.onStatus("Downloading game data…");
            }

            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(directUrl).openConnection();
                conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
                conn.setReadTimeout(READ_TIMEOUT_MS);
                conn.setRequestProperty("User-Agent", USER_AGENT);
                conn.setInstanceFollowRedirects(true);
                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) {
                    throw new IOException("Download server returned HTTP " + code);
                }
                long total = conn.getContentLengthLong();
                File filesDir = context.getExternalFilesDir(null);
                if (filesDir == null) {
                    throw new IOException("Cannot access the app's external storage directory");
                }
                try (InputStream in = new BufferedInputStream(conn.getInputStream(), 64 * 1024)) {
                    GameDataImporter.ImportResult res = GameDataImporter.importFromStream(
                            in, total, filesDir,
                            (percent, extractedFiles, currentPath) -> {
                                if (listener != null) {
                                    listener.onProgress(percent, extractedFiles, currentPath);
                                }
                            }, cancelled);
                    if (listener != null) {
                        listener.onFinished(res);
                    }
                }
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        } catch (Exception e) {
            if (listener != null) {
                listener.onError(e.getMessage() != null ? e.getMessage() : e.toString());
            }
        }
    }

    private static String readAll(InputStream in, int maxBytes) throws IOException {
        byte[] buf = new byte[8192];
        StringBuilder sb = new StringBuilder();
        int total = 0;
        int n;
        while ((n = in.read(buf)) != -1) {
            total += n;
            if (total > maxBytes) {
                break;
            }
            sb.append(new String(buf, 0, n, StandardCharsets.UTF_8));
        }
        return sb.toString();
    }
}
