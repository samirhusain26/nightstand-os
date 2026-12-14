package os.nightstand.app;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The phone-free photo drop: a tiny HTTP server on the Echo's Wi-Fi address. It serves one page
 * and takes one photo per POST as a raw body, only under /p/<128-bit token>; every other path is
 * 404 and no file on the device is ever served. Photos land in the inbox PhotoLibrary imports.
 */
final class UploadServer {
  static final long MAX_BYTES = 40L << 20;
  static final int MAX_FILES = 200;
  private static final int MAX_CONNECTIONS = 4, MAX_HEAD = 8192;
  private static final String CSP = "default-src 'none'; script-src 'unsafe-inline'; "
      + "style-src 'unsafe-inline'; connect-src 'self'; form-action 'none'; base-uri 'none'";

  /**
   * Called on a server thread whenever a count changes, a phone opens the page, or the server
   * closes; photoArrived when a new file landed in the inbox.
   */
  interface Listener {
    void changed(boolean photoArrived);
  }

  long idleMs = 10 * 60_000, graceMs = 60_000;
  final String token;
  private final File inbox, staging;
  private final byte[] page;
  private final Listener listener;
  private final long session = System.currentTimeMillis();
  private final AtomicInteger slots = new AtomicInteger(), received = new AtomicInteger(),
      rejected = new AtomicInteger(), connections = new AtomicInteger(), serial = new AtomicInteger();
  private volatile long lastActivity = System.currentTimeMillis(), stopAt = Long.MAX_VALUE;
  private volatile boolean phoneSeen, closed;
  private ServerSocket socket;

  UploadServer(File inbox, byte[] page, Listener listener) {
    this.inbox = inbox;
    this.staging = new File(inbox.getParentFile(), "incoming");
    this.page = page;
    this.listener = listener;
    byte[] random = new byte[16];
    new SecureRandom().nextBytes(random);
    StringBuilder hex = new StringBuilder();
    for (byte b : random) hex.append(String.format("%02x", b));
    token = hex.toString();
  }

  /** Listens on this address only: the Echo's Wi-Fi address, never 0.0.0.0. */
  void start(InetAddress address) throws IOException {
    inbox.mkdirs();
    staging.mkdirs();
    socket = new ServerSocket(0, 16, address);
    socket.setSoTimeout(1000);
    Thread t = new Thread(this::acceptLoop, "Photo-drop");
    t.setDaemon(true);
    t.start();
  }

  String url() {
    InetAddress a = socket.getInetAddress();
    String host = a instanceof Inet4Address ? a.getHostAddress() : "[" + a.getHostAddress() + "]";
    return "http://" + host + ":" + socket.getLocalPort() + "/p/" + token;
  }

  /** The page left the screen: keep going a little longer for uploads already on their way. */
  void finish() {
    stopAt = Math.min(stopAt, System.currentTimeMillis() + graceMs);
  }

  void stop() {
    stopAt = 0;
    try {
      socket.close();
    } catch (IOException | RuntimeException ignored) { /* Already closed. */ }
  }

  int received() {
    return received.get();
  }

  /** Files that were not a photo: refused by their first bytes. */
  int rejected() {
    return rejected.get();
  }

  boolean phoneSeen() {
    return phoneSeen;
  }

  boolean full() {
    return received.get() >= MAX_FILES;
  }

  boolean closed() {
    return closed;
  }

  private void acceptLoop() {
    while (true) {
      long now = System.currentTimeMillis();
      if (now >= stopAt || now - lastActivity >= idleMs) break;
      Socket s;
      try {
        s = socket.accept();
      } catch (SocketTimeoutException tick) {
        continue;
      } catch (IOException gone) {
        break;
      }
      if (connections.incrementAndGet() > MAX_CONNECTIONS) {
        connections.decrementAndGet();
        closeQuietly(s);
        continue;
      }
      Thread t = new Thread(() -> {
        try {
          handle(s);
        } catch (IOException | RuntimeException dropped) {
          // A phone that walked away mid-upload; its partial file is already gone.
        } finally {
          connections.decrementAndGet();
          closeQuietly(s);
        }
      }, "Photo-drop-request");
      t.setDaemon(true);
      t.start();
    }
    try {
      socket.close();
    } catch (IOException ignored) { /* Closed. */ }
    closed = true;
    listener.changed(false);
  }

  private static void closeQuietly(Socket s) {
    try {
      s.close();
    } catch (IOException ignored) { /* Closed. */ }
  }

  private void handle(Socket s) throws IOException {
    s.setSoTimeout(30_000);
    InputStream in = new BufferedInputStream(s.getInputStream());
    OutputStream out = s.getOutputStream();
    String head = readHead(in);
    if (head == null) return;
    String[] lines = head.split("\r\n");
    String[] request = lines[0].split(" ");
    if (request.length != 3) {
      send(out, 404, "Not Found", "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
      return;
    }
    String method = request[0], path = request[1];
    int query = path.indexOf('?');
    if (query >= 0) path = path.substring(0, query);
    long length = -1;
    for (int i = 1; i < lines.length; i++) {
      String line = lines[i].toLowerCase(Locale.ROOT);
      if (line.startsWith("content-length:")) {
        try {
          length = Long.parseLong(line.substring(15).trim());
        } catch (NumberFormatException bad) {
          length = -1;
        }
      }
    }
    String base = "/p/" + token;
    if (method.equals("GET") && same(path, base)) {
      lastActivity = System.currentTimeMillis();
      phoneSeen = true;
      listener.changed(false);
      send(out, 200, "OK", "text/html; charset=utf-8", page);
    } else if (method.equals("POST") && same(path, base + "/photo")) {
      lastActivity = System.currentTimeMillis();
      upload(in, out, length);
      lastActivity = System.currentTimeMillis();
    } else {
      send(out, 404, "Not Found", "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
    }
  }

  /** Constant-time, so the token cannot be guessed a character at a time. */
  private static boolean same(String a, String b) {
    return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
  }

  private static String readHead(InputStream in) throws IOException {
    StringBuilder head = new StringBuilder();
    while (head.length() < MAX_HEAD) {
      int c = in.read();
      if (c < 0) return null;
      head.append((char) c);
      int n = head.length();
      if (n >= 4 && head.charAt(n - 4) == '\r' && head.charAt(n - 3) == '\n' && head.charAt(n - 2) == '\r'
          && head.charAt(n - 1) == '\n') return head.substring(0, n - 4);
    }
    return null;
  }

  private void upload(InputStream in, OutputStream out, long length) throws IOException {
    if (length < 0) {
      reply(out, 411, "Length Required", "length");
      return;
    }
    if (length > MAX_BYTES) {
      reply(out, 413, "Payload Too Large", "too-big");
      return;
    }
    if (slots.incrementAndGet() > MAX_FILES) {
      slots.decrementAndGet();
      skip(in, length);
      reply(out, 429, "Too Many Requests", "full");
      return;
    }
    boolean stored = false;
    File part = null;
    try {
      byte[] first = new byte[12];
      int n = readFully(in, first, (int) Math.min(first.length, length));
      if (n < Math.min(first.length, length)) return;
      String ext = photoType(first, n);
      if (ext == null) {
        rejected.incrementAndGet();
        listener.changed(false);
        skip(in, length - n);
        reply(out, 415, "Unsupported Media Type", "not-a-photo");
        return;
      }
      String name = String.format(Locale.ROOT, "upload-%d-%03d.%s", session, serial.incrementAndGet(), ext);
      part = new File(staging, name + ".part");
      try (OutputStream file = new FileOutputStream(part)) {
        file.write(first, 0, n);
        byte[] buffer = new byte[64 * 1024];
        long left = length - n;
        while (left > 0) {
          int r = in.read(buffer, 0, (int) Math.min(buffer.length, left));
          if (r < 0) return;
          file.write(buffer, 0, r);
          left -= r;
        }
      }
      // Renamed in whole, so PhotoLibrary's scan never sees half a photo.
      if (!part.renameTo(new File(inbox, name))) throw new IOException("rename failed");
      stored = true;
      received.incrementAndGet();
      listener.changed(true);
      reply(out, 200, "OK", "ok");
    } finally {
      if (!stored) {
        slots.decrementAndGet();
        if (part != null) part.delete();
      }
    }
  }

  private void reply(OutputStream out, int code, String reason, String result) throws IOException {
    String json = "{\"result\":\"" + result + "\",\"received\":" + received.get() + ",\"left\":"
        + Math.max(0, MAX_FILES - received.get()) + "}";
    send(out, code, reason, "application/json", json.getBytes(StandardCharsets.UTF_8));
  }

  private static void send(OutputStream out, int code, String reason, String type, byte[] body) throws IOException {
    String head = "HTTP/1.1 " + code + " " + reason + "\r\nContent-Type: " + type + "\r\nContent-Length: "
        + body.length + "\r\nConnection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\n"
        + "Referrer-Policy: no-referrer\r\nContent-Security-Policy: " + CSP + "\r\n\r\n";
    out.write(head.getBytes(StandardCharsets.US_ASCII));
    out.write(body);
    out.flush();
  }

  private static int readFully(InputStream in, byte[] b, int want) throws IOException {
    int n = 0;
    while (n < want) {
      int r = in.read(b, n, want - n);
      if (r < 0) break;
      n += r;
    }
    return n;
  }

  /** Reads and drops the rest of a refused body, so the phone gets the answer instead of a reset. */
  private static void skip(InputStream in, long left) throws IOException {
    byte[] buffer = new byte[64 * 1024];
    while (left > 0) {
      int r = in.read(buffer, 0, (int) Math.min(buffer.length, left));
      if (r < 0) return;
      left -= r;
    }
  }

  /** The file extension for a JPEG, PNG, WebP or HEIF by its first bytes; null for anything else. */
  static String photoType(byte[] b, int n) {
    if (n >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return "jpg";
    if (n >= 8 && (b[0] & 0xFF) == 0x89 && ascii(b, 1, "PNG") && b[4] == 0x0D && b[5] == 0x0A && b[6] == 0x1A
        && b[7] == 0x0A) return "png";
    if (n >= 12 && ascii(b, 0, "RIFF") && ascii(b, 8, "WEBP")) return "webp";
    if (n >= 12 && ascii(b, 4, "ftyp")) {
      String brand = new String(b, 8, 4, StandardCharsets.US_ASCII);
      // AVIF is left out: BitmapFactory on Android 11 cannot decode it.
      switch (brand) {
        case "heic": case "heix": case "hevc": case "hevx": case "heim": case "heis": case "mif1": case "msf1":
          return "heic";
        default:
          return null;
      }
    }
    return null;
  }

  private static boolean ascii(byte[] b, int at, String s) {
    for (int i = 0; i < s.length(); i++) if (b[at + i] != s.charAt(i)) return false;
    return true;
  }
}
