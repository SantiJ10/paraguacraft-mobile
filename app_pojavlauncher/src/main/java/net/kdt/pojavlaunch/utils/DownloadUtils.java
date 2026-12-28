package net.kdt.pojavlaunch.utils;

import android.os.Build;
import android.util.Log;

import androidx.annotation.Nullable;

import java.io.*;
import java.net.*;
import java.nio.charset.*;
import java.util.concurrent.Callable;

import net.kdt.pojavlaunch.*;
import org.apache.commons.io.*;

@SuppressWarnings("IOStreamConstructor")
public class DownloadUtils {
    public static final String USER_AGENT = Tools.APP_NAME;
    private static final int CONNECT_TIME_OUT = 20000;
    private static final int READ_TIME_OUT = 60000;
    private static final int MAX_REDIRECTS = 5;
    private static final int MAX_TRANSIENT_RETRIES = 3;
    private static final long MIN_FREE_SPACE_MARGIN_BYTES = 24L * 1024L * 1024L;

    public static class HttpStatusException extends IOException {
        public final int statusCode;
        public final String url;

        public HttpStatusException(int statusCode, String message, String url) {
            super("HTTP " + statusCode + (message != null && !message.isEmpty() ? " (" + message + ")" : "") + " for " + url);
            this.statusCode = statusCode;
            this.url = url;
        }
    }

    private static HttpURLConnection openWithRedirects(String urlInput, @Nullable String rangeHeader) throws IOException {
        String currentUrl = urlInput;
        for (int hops = 0; hops <= MAX_REDIRECTS; hops++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(currentUrl).openConnection();
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setConnectTimeout(CONNECT_TIME_OUT);
            conn.setReadTimeout(READ_TIME_OUT);
            conn.setInstanceFollowRedirects(false);
            conn.setDoInput(true);
            if (rangeHeader != null && !rangeHeader.isEmpty()) {
                conn.setRequestProperty("Range", rangeHeader);
            }
            conn.connect();
            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307 || code == 308) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (location == null || location.isEmpty()) {
                    throw new HttpStatusException(code, "Redirect without Location", currentUrl);
                }
                currentUrl = new URL(new URL(currentUrl), location).toString();
                continue;
            }
            return conn;
        }
        throw new IOException("Too many redirects for " + urlInput);
    }

    private static boolean isRetryableStatus(int code) {
        return code == 408 || code == 429 || code == 500 || code == 502 || code == 503 || code == 504;
    }

    private static boolean isRetryableException(IOException e) {
        if (e instanceof InterruptedIOException && !(e instanceof SocketTimeoutException)) return false;
        if (e instanceof HttpStatusException) return isRetryableStatus(((HttpStatusException) e).statusCode);
        return true;
    }

    private static void sleepBackoff(int attempt, @Nullable HttpURLConnection conn) throws IOException {
        long delayMs = 600L * (1L << Math.min(attempt, 4));
        if (conn != null) {
            String retryAfter = conn.getHeaderField("Retry-After");
            if (retryAfter != null) {
                try {
                    long sec = Long.parseLong(retryAfter.trim());
                    if (sec > 0 && sec <= 30) delayMs = Math.max(delayMs, sec * 1000L);
                } catch (NumberFormatException ignored) {}
            }
        }
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            InterruptedIOException ioe = new InterruptedIOException("Download interrupted");
            ioe.initCause(ie);
            throw ioe;
        }
    }

    private static long getConnectionContentLength(HttpURLConnection conn) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            return conn.getContentLengthLong();
        }
        String header = conn.getHeaderField("Content-Length");
        if (header != null) {
            try {
                return Long.parseLong(header.trim());
            } catch (NumberFormatException ignored) {}
        }
        return conn.getContentLength();
    }

    public static void download(String url, OutputStream os) throws IOException {
        download(new URL(url), os);
    }

    public static void download(URL url, OutputStream os) throws IOException {
        String urlStr = url.toString();
        IOException lastErr = null;
        for (int attempt = 0; attempt < MAX_TRANSIENT_RETRIES; attempt++) {
            HttpURLConnection conn = null;
            try {
                conn = openWithRedirects(urlStr, null);
                int code = conn.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) {
                    HttpStatusException statusEx = new HttpStatusException(code, conn.getResponseMessage(), urlStr);
                    if (isRetryableStatus(code) && attempt + 1 < MAX_TRANSIENT_RETRIES) {
                        lastErr = statusEx;
                        sleepBackoff(attempt, conn);
                        continue;
                    }
                    throw statusEx;
                }
                long expected = getConnectionContentLength(conn);
                long copied = 0;
                byte[] buf = new byte[16384];
                try (InputStream is = conn.getInputStream()) {
                    int n;
                    while ((n = is.read(buf)) != -1) {
                        os.write(buf, 0, n);
                        copied += n;
                    }
                }
                if (expected >= 0 && copied != expected) {
                    throw new IOException("Truncated response (" + copied + "/" + expected + " bytes) from " + urlStr);
                }
                return;
            } catch (IOException e) {
                lastErr = e;
                // Only retry before writing bytes to caller's OutputStream (or on ByteArrayOutputStream reset)
                if (os instanceof ByteArrayOutputStream && isRetryableException(e) && attempt + 1 < MAX_TRANSIENT_RETRIES) {
                    ((ByteArrayOutputStream) os).reset();
                    sleepBackoff(attempt, conn);
                    continue;
                }
                throw e;
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        throw lastErr != null ? lastErr : new IOException("Unable to download from " + urlStr);
    }

    public static String downloadString(String url) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        download(url, bos);
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    public static void downloadFile(String url, File out) throws IOException {
        downloadToFile(url, out, null, null);
    }

    public static void downloadFileMonitored(String urlInput, File outputFile, @Nullable byte[] buffer,
                                             Tools.DownloaderFeedback monitor) throws IOException {
        downloadToFile(urlInput, outputFile, buffer, monitor);
    }

    public static boolean isZipOrJarExtension(@Nullable File file) {
        if (file == null) return false;
        String name = file.getName().toLowerCase(java.util.Locale.ROOT);
        return name.endsWith(".jar") || name.endsWith(".zip") || name.endsWith(".aar") || name.endsWith(".mrpack");
    }

    public static boolean isValidZipOrJar(@Nullable File file) {
        if (file == null || !file.isFile() || file.length() < 22) return false;
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(file)) {
            return zip.size() >= 0;
        } catch (Throwable t) {
            return false;
        }
    }

    public static File partFileFor(File outputFile) {
        return new File(outputFile.getParentFile(), outputFile.getName() + ".part");
    }

    /**
     * Download with HTTP Range resume to a sibling .part file, Content-Length & Content-Range
     * validation, bounded retries with backoff, and atomic rename on completion.
     */
    private static void downloadToFile(String urlInput, File outputFile, @Nullable byte[] buffer,
                                       @Nullable Tools.DownloaderFeedback monitor) throws IOException {
        IOException lastErr = null;
        boolean allowRange = true;
        for (int attempt = 0; attempt < MAX_TRANSIENT_RETRIES; attempt++) {
            try {
                downloadToFileInternal(urlInput, outputFile, buffer, monitor, allowRange);
                return;
            } catch (IOException e) {
                lastErr = e;
                if (!isRetryableException(e) || attempt + 1 >= MAX_TRANSIENT_RETRIES) {
                    throw e;
                }
                // On second failure, discard .part and do a clean full download.
                if (attempt >= 1) {
                    allowRange = false;
                    File part = partFileFor(outputFile);
                    if (part.exists()) part.delete();
                }
                sleepBackoff(attempt, null);
            }
        }
        throw lastErr != null ? lastErr : new IOException("Unable to download from " + urlInput);
    }

    private static void downloadToFileInternal(String urlInput, File outputFile, @Nullable byte[] buffer,
                                               @Nullable Tools.DownloaderFeedback monitor, boolean allowRange) throws IOException {
        FileUtils.ensureParentDirectory(outputFile);
        File partFile = partFileFor(outputFile);
        long existing = (allowRange && partFile.isFile()) ? partFile.length() : 0L;
        if (!allowRange && partFile.exists()) {
            partFile.delete();
            existing = 0L;
        }

        HttpURLConnection conn = null;
        try {
            conn = openWithRedirects(urlInput, existing > 0 ? "bytes=" + existing + "-" : null);
            int code = conn.getResponseCode();
            if (code == 416) {
                conn.disconnect();
                conn = null;
                partFile.delete();
                if (allowRange) {
                    downloadToFileInternal(urlInput, outputFile, buffer, monitor, false);
                    return;
                }
                throw new HttpStatusException(416, "Range Not Satisfiable", urlInput);
            }
            if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                throw new HttpStatusException(code, conn.getResponseMessage(), urlInput);
            }

            boolean append = false;
            if (existing > 0 && code == HttpURLConnection.HTTP_PARTIAL) {
                String contentRange = conn.getHeaderField("Content-Range");
                if (contentRange != null && contentRange.startsWith("bytes " + existing + "-")) {
                    append = true;
                } else {
                    // Server returned unexpected range; restart clean without Range.
                    conn.disconnect();
                    conn = null;
                    partFile.delete();
                    downloadToFileInternal(urlInput, outputFile, buffer, monitor, false);
                    return;
                }
            }
            if (!append) existing = 0L;

            long bodyLength = getConnectionContentLength(conn);
            long expectedTotal = bodyLength < 0 ? -1L : (append ? existing + bodyLength : bodyLength);
            if (bodyLength > 0) {
                File parent = outputFile.getParentFile();
                if (parent != null) {
                    long usable = parent.getUsableSpace();
                    if (usable > 0 && usable < bodyLength + MIN_FREE_SPACE_MARGIN_BYTES) {
                        throw new IOException("Espacio insuficiente en almacenamiento ("
                                + (usable / (1024 * 1024)) + " MB libres, se necesitan "
                                + ((bodyLength + MIN_FREE_SPACE_MARGIN_BYTES) / (1024 * 1024)) + " MB)");
                    }
                }
            }

            int progressTotal = expectedTotal < 0 ? -1 : (int) Math.min(expectedTotal, Integer.MAX_VALUE);
            if (buffer == null) buffer = new byte[65536];
            long overall = existing;
            try (InputStream readStr = conn.getInputStream();
                 FileOutputStream fos = new FileOutputStream(partFile, append)) {
                int current;
                while ((current = readStr.read(buffer)) != -1) {
                    if (Thread.currentThread().isInterrupted()) {
                        throw new InterruptedIOException("Download cancelled");
                    }
                    overall += current;
                    fos.write(buffer, 0, current);
                    if (monitor != null) {
                        monitor.updateProgress((int) Math.min(overall, Integer.MAX_VALUE), progressTotal);
                    }
                }
                fos.flush();
            }

            if (expectedTotal >= 0 && overall != expectedTotal) {
                throw new IOException("Truncated download (" + overall + "/" + expectedTotal + " bytes) from " + urlInput);
            }

            if (isZipOrJarExtension(outputFile) && !isValidZipOrJar(partFile)) {
                partFile.delete();
                if (allowRange && existing > 0) {
                    conn.disconnect();
                    conn = null;
                    downloadToFileInternal(urlInput, outputFile, buffer, monitor, false);
                    return;
                }
                throw new IOException("Corrupt or truncated ZIP/JAR downloaded from " + urlInput);
            }
            if (outputFile.exists() && !outputFile.delete()) {
                org.apache.commons.io.FileUtils.deleteQuietly(outputFile);
            }
            if (!partFile.renameTo(outputFile)) {
                org.apache.commons.io.FileUtils.copyFile(partFile, outputFile);
                partFile.delete();
            }
        } catch (IOException e) {
            if (partFile.exists() && partFile.length() < 1) {
                partFile.delete();
            }
            throw e;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    public static <T> T downloadStringCached(String url, String cacheName, ParseCallback<T> parseCallback) throws IOException, ParseException{
        File cacheDestination = new File(Tools.DIR_CACHE, "string_cache/"+cacheName);
        if(cacheDestination.isFile() &&
                cacheDestination.canRead() &&
                System.currentTimeMillis() < (cacheDestination.lastModified() + 86400000)) {
            try (FileInputStream fis = new FileInputStream(cacheDestination)) {
                String cachedString = Tools.read(fis);
                return parseCallback.process(cachedString);
            }catch(IOException e) {
                Log.i("DownloadUtils", "Failed to read the cached file", e);
            }catch (ParseException e) {
                Log.i("DownloadUtils", "Failed to parse the cached file", e);
            }
        }
        String urlContent = DownloadUtils.downloadString(url);
        T parseResult = parseCallback.process(urlContent);

        boolean tryWriteCache;
        if(cacheDestination.exists()) {
            tryWriteCache = cacheDestination.canWrite();
        } else {
            tryWriteCache = FileUtils.ensureParentDirectorySilently(cacheDestination);
        }

        if(tryWriteCache) try {
            Tools.write(cacheDestination.getAbsolutePath(), urlContent);
        }catch(IOException e) {
            Log.i("DownloadUtils", "Failed to cache the string", e);
        }
        return parseResult;
    }

    private static <T> T downloadFile(Callable<T> downloadFunction) throws IOException{
        try {
            return downloadFunction.call();
        } catch (IOException e){
            throw e;
        }
        catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static boolean verifyFile(File file, @Nullable String sha1) {
        if (file == null || !file.isFile() || file.length() <= 0) return false;
        if (isZipOrJarExtension(file) && !isValidZipOrJar(file)) return false;
        return sha1 == null || Tools.compareSHA1(file, sha1);
    }

    public static <T> T ensureSha1(File outputFile, @Nullable String sha1, Callable<T> downloadFunction) throws IOException {
        if(sha1 == null) {
            if(verifyFile(outputFile, null)) return null;
            if(outputFile.exists()) outputFile.delete();
            File part = partFileFor(outputFile);
            if(part.exists()) part.delete();
            return downloadFile(downloadFunction);
        }

        int attempts = 0;
        boolean fileOkay = verifyFile(outputFile, sha1);
        T result = null;
        while (attempts < 3 && !fileOkay){
            attempts++;
            if (outputFile.exists()) outputFile.delete();
            File part = partFileFor(outputFile);
            if (part.exists()) part.delete();
            result = downloadFile(downloadFunction);
            fileOkay = verifyFile(outputFile, sha1);
        }
        if(!fileOkay) {
            if (outputFile.exists()) outputFile.delete();
            throw new SHA1VerificationException("SHA1 verification failed after 3 download attempts");
        }
        return result;
    }

    /**
     * Get the content length for a given URL.
     * @param url the URL to get the length for
     * @return the length in bytes or -1 if not available
     * @throws IOException if an I/O error occurs.
     */
    public static long getContentLength(String url) throws IOException {
        HttpURLConnection urlConnection = (HttpURLConnection) new URL(url).openConnection();
        try {
            urlConnection.setRequestMethod("HEAD");
            urlConnection.setRequestProperty("User-Agent", USER_AGENT);
            urlConnection.setConnectTimeout(CONNECT_TIME_OUT);
            urlConnection.setReadTimeout(READ_TIME_OUT);
            urlConnection.setDoInput(false);
            urlConnection.setDoOutput(false);
            urlConnection.connect();
            int responseCode = urlConnection.getResponseCode();
            if(responseCode >= 200 && responseCode <= 299) return getConnectionContentLength(urlConnection);
            return -1;
        } finally {
            urlConnection.disconnect();
        }
    }

    public interface ParseCallback<T> {
        T process(String input) throws ParseException;
    }
    public static class ParseException extends Exception {
        public ParseException(Exception e) {
            super(e);
        }
    }

    public static class SHA1VerificationException extends IOException {
        public SHA1VerificationException(String message) {
            super(message);
        }
    }
}
