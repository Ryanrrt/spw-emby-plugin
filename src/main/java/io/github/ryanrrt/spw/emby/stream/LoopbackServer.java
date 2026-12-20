package io.github.ryanrrt.spw.emby.stream;

import io.github.ryanrrt.spw.emby.i18n.I18n;
import io.github.ryanrrt.spw.emby.model.EmbyModels.Song;
import io.github.ryanrrt.spw.emby.net.EmbyClient;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.regex.*;

/** 仅监听 127.0.0.1 随机端口，只解析本会话登记的不透明路径；认证令牌不进入队列 URL。 */
public final class LoopbackServer implements AutoCloseable {
    private record Target(String songId, String mediaSourceId) {}

    private final EmbyClient client;
    private final AudioCache cache;
    private final Consumer<String> error;
    private final ServerSocket server;
    private final Set<Socket> sockets = ConcurrentHashMap.newKeySet();
    private final Map<String, Target> routes = new ConcurrentHashMap<>();
    private final Map<String, String> songs = new ConcurrentHashMap<>();
    private final ExecutorService pool =
            new ThreadPoolExecutor(
                    4,
                    4,
                    0,
                    TimeUnit.SECONDS,
                    new ArrayBlockingQueue<>(16),
                    r -> {
                        Thread t = new Thread(r, "emby-stream");
                        t.setDaemon(true);
                        return t;
                    });
    private volatile boolean closed;
    private static final Pattern CONTENT_RANGE = Pattern.compile("bytes (\\d+)-(\\d+)/(\\d+)");

    public LoopbackServer(EmbyClient client, AudioCache cache, Consumer<String> error)
            throws IOException {
        this.client = client;
        this.cache = cache;
        this.error = error;
        server = new ServerSocket();
        server.bind(new InetSocketAddress("127.0.0.1", 0), 16);
        Thread t = new Thread(this::accept, "emby-listener");
        t.setDaemon(true);
        t.start();
    }

    public synchronized String url(Song song) {
        return url(song.id(), song.mediaSourceId());
    }

    public synchronized String url(String id, String mediaSourceId) {
        if (closed) throw new IllegalStateException("Stream server closed");
        return songs.computeIfAbsent(
                id,
                k -> {
                    String path = "/audio/" + UUID.randomUUID();
                    routes.put(path, new Target(k, mediaSourceId == null ? "" : mediaSourceId));
                    return "http://127.0.0.1:" + server.getLocalPort() + path;
                });
    }

    public boolean owns(String url) {
        return url != null && songs.containsValue(url);
    }

    private void accept() {
        while (!closed)
            try {
                Socket s = server.accept();
                s.setSoTimeout(15000);
                sockets.add(s);
                try {
                    pool.execute(() -> serve(s));
                } catch (RejectedExecutionException e) {
                    sockets.remove(s);
                    s.close();
                }
            } catch (IOException e) {
                if (!closed) error.accept(I18n.current().errLoopbackUnavailable);
            }
    }

    private static String line(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (int i = 0; i < limit; i++) {
            int c = in.read();
            if (c < 0) throw new EOFException();
            if (c == '\n') return b.toString(StandardCharsets.ISO_8859_1).replace("\r", "");
            b.write(c);
        }
        throw new IOException("Request header limit");
    }

    private void serve(Socket socket) {
        boolean sent = false;
        try {
            InputStream in = new BufferedInputStream(socket.getInputStream());
            OutputStream out = new BufferedOutputStream(socket.getOutputStream());
            String[] request = line(in, 4096).split(" ");
            if (request.length != 3) {
                fail(out, 400);
                return;
            }
            boolean head = request[0].equals("HEAD");
            if (!head && !request[0].equals("GET")) {
                fail(out, 405);
                return;
            }
            Map<String, String> h = new HashMap<>();
            int total = 0;
            while (true) {
                String l = line(in, 8192);
                total += l.length();
                if (total > 32768) throw new IOException("Header limit");
                if (l.isEmpty()) break;
                int sep = l.indexOf(':');
                if (sep < 1) throw new IOException("Invalid header");
                String name = l.substring(0, sep).toLowerCase(Locale.ROOT);
                if (h.put(name, l.substring(sep + 1).trim()) != null)
                    throw new IOException("Duplicate header");
            }
            Target target = routes.get(request[1]);
            if (target == null) {
                fail(out, 404);
                return;
            }
            if (h.containsKey("origin")) {
                fail(out, 403);
                return;
            }
            String range = h.get("range");
            ByteRange parsed;
            try {
                parsed = ByteRange.parse(range);
            } catch (IllegalArgumentException e) {
                fail(out, 416);
                return;
            }
            String key = AudioCache.key(client.identity(), target.songId(), range);
            AudioCache.Entry hit = cache.get(key);
            if (hit != null) {
                try (InputStream file = java.nio.file.Files.newInputStream(hit.path())) {
                    headers(
                            out,
                            hit.status(),
                            hit.type(),
                            hit.length(),
                            hit.contentRange(),
                            hit.ranges());
                    sent = true;
                    if (!head) file.transferTo(out);
                    out.flush();
                    return;
                } catch (java.nio.file.NoSuchFileException ignored) {
                }
            }
            HttpURLConnection c = client.openAudioStream(target.songId(), target.mediaSourceId(), range);
            try {
                int status = c.getResponseCode();
                if (status == 416) {
                    String cr = c.getHeaderField("Content-Range");
                    headers(
                            out,
                            416,
                            "text/plain",
                            0,
                            cr != null && cr.matches("bytes \\*/\\d+") ? cr : null,
                            false);
                    return;
                }
                if (status != 200 && status != 206) throw EmbyClient.httpError(status);
                long length = c.getContentLengthLong();
                String cr = c.getHeaderField("Content-Range");
                long responseStart = 0;
                boolean ranges = "bytes".equalsIgnoreCase(c.getHeaderField("Accept-Ranges"));
                if (status == 206) {
                    Matcher m = CONTENT_RANGE.matcher(cr == null ? "" : cr);
                    if (parsed == null || !m.matches())
                        throw new EmbyClient.ApiException(I18n.current().errAudioInvalidPartial);
                    long start = Long.parseLong(m.group(1)),
                            end = Long.parseLong(m.group(2)),
                            size = Long.parseLong(m.group(3));
                    long[] expected = parsed.resolve(size);
                    if (start != expected[0]
                            || end != expected[1]
                            || end < start
                            || end >= size
                            || (length >= 0 && length != end - start + 1))
                        throw new EmbyClient.ApiException(I18n.current().errAudioRangeMismatch);
                    length = end - start + 1;
                    ranges = true;
                    responseStart = start;
                } else {
                    cr = null;
                }
                String type = c.getContentType();
                if (type == null) type = "application/octet-stream";
                String low = type.toLowerCase(Locale.ROOT);
                if (low.contains("json") || low.contains("xml") || low.startsWith("text/"))
                    throw new EmbyClient.ApiException(I18n.current().errAudioErrorDocument);
                try (InputStream body = c.getInputStream()) {
                    byte[] prefix =
                            body.readNBytes((int) (length >= 0 ? Math.min(length, 256) : 256));
                    String sample =
                            new String(prefix, StandardCharsets.UTF_8)
                                    .replaceFirst("^\\uFEFF", "")
                                    .stripLeading();
                    if (responseStart == 0
                            && (sample.startsWith("<")
                                    || sample.startsWith("{")
                                    || sample.startsWith("[")))
                        throw new EmbyClient.ApiException(I18n.current().errAudioXmlJsonRejected);
                    if (length > 0 && prefix.length == 0) throw new EOFException();
                    headers(out, status, type, length, cr, ranges);
                    sent = true;
                    if (head) return;
                    AudioCache.Writer writer = null;
                    try {
                        writer = cache.begin(key, status, type, cr, ranges, length);
                    } catch (IOException ignored) {
                    }
                    try {
                        out.write(prefix);
                        out.flush();
                        if (writer != null) writer.write(prefix, 0, prefix.length);
                        long count = prefix.length;
                        byte[] b = new byte[32768];
                        int n;
                        while ((n = body.read(b)) != -1) {
                            if (closed || Thread.currentThread().isInterrupted())
                                throw new IOException("Cancelled");
                            count += n;
                            if (length >= 0 && count > length)
                                throw new IOException("Unexpected response length");
                            out.write(b, 0, n);
                            out.flush();
                            if (writer != null)
                                try {
                                    writer.write(b, 0, n);
                                } catch (IOException ex) {
                                    writer.close();
                                    writer = null;
                                }
                        }
                        if (length >= 0 && count != length) throw new EOFException();
                        if (writer != null) writer.commit();
                    } finally {
                        if (writer != null) writer.close();
                    }
                }
            } finally {
                client.release(c);
            }
        } catch (Exception e) {
            if (!closed) {
                if (!sent)
                    try {
                        fail(socket.getOutputStream(), 502);
                    } catch (IOException ignored) {
                    }
                error.accept(
                        e instanceof EmbyClient.ApiException
                                ? e.getMessage()
                                : I18n.current().errAudioReadInterrupted);
            }
        } finally {
            sockets.remove(socket);
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static void fail(OutputStream out, int code) throws IOException {
        headers(out, code, "text/plain", 0, null, false);
    }

    private static void headers(
            OutputStream out, int status, String type, long length, String range, boolean ranges)
            throws IOException {
        StringBuilder s =
                new StringBuilder("HTTP/1.1 ")
                        .append(status)
                        .append(" ")
                        .append(
                                switch (status) {
                                    case 200 -> "OK";
                                    case 206 -> "Partial Content";
                                    case 416 -> "Range Not Satisfiable";
                                    default -> "Error";
                                })
                        .append("\r\nConnection: close\r\nCache-Control: no-store\r\n");
        if (type.indexOf('\r') >= 0 || type.indexOf('\n') >= 0) type = "application/octet-stream";
        s.append("Content-Type: ").append(type).append("\r\n");
        if (length >= 0) s.append("Content-Length: ").append(length).append("\r\n");
        if (range != null) s.append("Content-Range: ").append(range).append("\r\n");
        if (ranges) s.append("Accept-Ranges: bytes\r\n");
        out.write(s.append("\r\n").toString().getBytes(StandardCharsets.ISO_8859_1));
        out.flush();
    }

    public void cancelRequests() {
        sockets.forEach(
                s -> {
                    try {
                        s.close();
                    } catch (IOException ignored) {
                    }
                });
    }

    @Override
    public synchronized void close() {
        closed = true;
        routes.clear();
        songs.clear();
        try {
            server.close();
        } catch (IOException ignored) {
        }
        cancelRequests();
        pool.shutdownNow();
    }
}
