package com.metrosuite.theme;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URL;
import java.util.Map;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Android 4.2.2 (API 17) TLSv1.2-enabled HTTP/HTTPS helper.
 * On Jelly Bean 4.2.2, TLSv1.2 exists in OpenSSL/Conscrypt but is disabled by default
 * on SSLSockets; this factory explicitly enables TLSv1.2 and TLSv1.1 so modern HTTPS
 * endpoints (OpenStreetMap, OSRM, OpenAI, Anthropic, Gemini, GitHub) work reliably.
 */
public final class MetroHttp {

    public static final String USER_AGENT = "MetroSuite/1.0 (Android 4.2.2; API 17)";

    private static SSLSocketFactory cachedTlsFactory;

    public static final class Response {
        public final int code;
        public final String body;
        public final String contentType;

        public Response(int code, String body, String contentType) {
            this.code = code;
            this.body = body;
            this.contentType = contentType;
        }

        public boolean isOk() {
            return code >= 200 && code < 300;
        }
    }

    private MetroHttp() {}

    public static synchronized SSLSocketFactory getTls12SocketFactory() {
        if (cachedTlsFactory != null) return cachedTlsFactory;
        try {
            SSLContext sc = SSLContext.getInstance("TLS");
            sc.init(null, null, null);
            cachedTlsFactory = new Tls12SocketFactory(sc.getSocketFactory());
        } catch (Throwable t) {
            cachedTlsFactory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        }
        return cachedTlsFactory;
    }

    public static HttpURLConnection open(String urlStr, String method, Map<String, String> headers,
                                         int connectMs, int readMs) throws IOException {
        URL url = new URL(urlStr);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        if (conn instanceof HttpsURLConnection) {
            ((HttpsURLConnection) conn).setSSLSocketFactory(getTls12SocketFactory());
        }
        conn.setRequestMethod(method);
        conn.setConnectTimeout(connectMs);
        conn.setReadTimeout(readMs);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", USER_AGENT);
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    conn.setRequestProperty(e.getKey(), e.getValue());
                }
            }
        }
        return conn;
    }

    public static Response get(String urlStr, Map<String, String> headers, int timeoutMs) throws IOException {
        HttpURLConnection conn = open(urlStr, "GET", headers, timeoutMs, timeoutMs);
        return readResponse(conn);
    }

    public static Response postJson(String urlStr, Map<String, String> headers, String jsonBody,
                                    int timeoutMs) throws IOException {
        HttpURLConnection conn = open(urlStr, "POST", headers, 20000, timeoutMs);
        conn.setDoOutput(true);
        if (headers == null || !headers.containsKey("Content-Type")) {
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        }
        byte[] data = jsonBody != null ? jsonBody.getBytes("UTF-8") : new byte[0];
        conn.setFixedLengthStreamingMode(data.length);
        OutputStream os = conn.getOutputStream();
        try {
            os.write(data);
            os.flush();
        } finally {
            os.close();
        }
        return readResponse(conn);
    }

    public static byte[] getBytes(String urlStr, Map<String, String> headers, int timeoutMs) throws IOException {
        HttpURLConnection conn = open(urlStr, "GET", headers, timeoutMs, timeoutMs);
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code);
            }
            InputStream is = new BufferedInputStream(conn.getInputStream());
            try {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) != -1) {
                    bos.write(buf, 0, n);
                }
                return bos.toByteArray();
            } finally {
                is.close();
            }
        } finally {
            conn.disconnect();
        }
    }

    public static long downloadToFile(String urlStr, Map<String, String> headers, File dest,
                                      int timeoutMs) throws IOException {
        HttpURLConnection conn = open(urlStr, "GET", headers, 20000, timeoutMs);
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code);
            }
            File parent = dest.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            InputStream is = new BufferedInputStream(conn.getInputStream());
            FileOutputStream fos = new FileOutputStream(dest);
            long total = 0;
            try {
                byte[] buf = new byte[16384];
                int n;
                while ((n = is.read(buf)) != -1) {
                    fos.write(buf, 0, n);
                    total += n;
                }
                fos.flush();
            } finally {
                fos.close();
                is.close();
            }
            return total;
        } finally {
            conn.disconnect();
        }
    }

    private static Response readResponse(HttpURLConnection conn) throws IOException {
        try {
            int code = conn.getResponseCode();
            String ct = conn.getContentType();
            InputStream is = (code >= 200 && code < 400) ? conn.getInputStream() : conn.getErrorStream();
            String body = "";
            if (is != null) {
                try {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = is.read(buf)) != -1) {
                        bos.write(buf, 0, n);
                    }
                    body = bos.toString("UTF-8");
                } finally {
                    is.close();
                }
            }
            return new Response(code, body, ct);
        } finally {
            conn.disconnect();
        }
    }

    private static final class Tls12SocketFactory extends SSLSocketFactory {
        private static final String[] PROTOCOLS = new String[] { "TLSv1.2", "TLSv1.1", "TLSv1" };
        private final SSLSocketFactory delegate;

        Tls12SocketFactory(SSLSocketFactory delegate) {
            this.delegate = delegate;
        }

        @Override public String[] getDefaultCipherSuites() { return delegate.getDefaultCipherSuites(); }
        @Override public String[] getSupportedCipherSuites() { return delegate.getSupportedCipherSuites(); }

        @Override
        public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
            return patch(delegate.createSocket(s, host, port, autoClose));
        }

        @Override
        public Socket createSocket(String host, int port) throws IOException {
            return patch(delegate.createSocket(host, port));
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
            return patch(delegate.createSocket(host, port, localHost, localPort));
        }

        @Override
        public Socket createSocket(InetAddress host, int port) throws IOException {
            return patch(delegate.createSocket(host, port));
        }

        @Override
        public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
            return patch(delegate.createSocket(address, port, localAddress, localPort));
        }

        private Socket patch(Socket s) {
            if (s instanceof SSLSocket) {
                try {
                    ((SSLSocket) s).setEnabledProtocols(PROTOCOLS);
                } catch (Throwable ignored) {
                    try {
                        ((SSLSocket) s).setEnabledProtocols(new String[] { "TLSv1.2", "TLSv1" });
                    } catch (Throwable ignored2) {}
                }
            }
            return s;
        }
    }
}
